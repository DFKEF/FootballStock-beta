package com.dfkef.footballstock.user.service;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.user.domain.Notification;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.MemberSettings;
import com.dfkef.footballstock.user.domain.NotificationType;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.dto.NotificationCreateData;
import com.dfkef.footballstock.user.dto.NotificationSendRequest;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.MemberSettingsRepository;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.user.dto.NotificationResponse;
import com.dfkef.footballstock.user.repository.NotificationRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원 알림을 만들고, 저장된 알림의 조회·읽음·삭제를 처리한다.
 * <p><b>알림을 만드는 곳</b>
 * <ul>
 *   <li>체결: {@code MatchingEngine}이 체결마다 매수·매도 당사자에게 {@code TRADE_EXECUTED}를 만든다.</li>
 *   <li>경기 종료: {@code EventIngestService}가 FT 처리 뒤 FT 수량을 받은 회원에게 {@code FIXTURE_FINISHED}를 만든다.</li>
 *   <li>배당: {@code FixtureSettlementService}가 경기 정산 뒤 {@code DIVIDEND_PAID}를 만들고, 정산 뒤 보완 지급은 기존 알림에 더한다.</li>
 *   <li>관리자 공지: {@code NotificationController.send}가 {@code ADMIN_NOTICE}를 보낸다.</li>
 * </ul>
 * <p><b>트랜잭션</b>: 만드는 메서드는 호출한 쪽의 트랜잭션에 참여한다. 그래서 체결·정산이 롤백되면 알림도 함께 사라진다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final MemberRepository memberRepository;
    private final MemberSettingsRepository memberSettingsRepository;
    private final HoldingRepository holdingRepository;
    private final Clock clock;

    /**
     * 사건 처리 트랜잭션 안에서 설정·수신 자격을 확인하고 알림을 저장한다.
     * <p><b>왜 한곳에서 만드나</b>: 체결·경기·배당·공지가 모두 같은 수신 자격과 같은 중복 기준을 따라야 한다.
     * 같은 회원·종류·사건 키({@code sourceKey})의 알림은 한 번만 저장한다.
     * <p><b>흐름</b>
     * <ol>
     *   <li>일반 회원이 아니거나 탈퇴했으면 만들지 않는다.</li>
     *   <li>회원 설정에서 이 종류를 껐거나 같은 사건 알림이 이미 있으면 만들지 않는다.</li>
     *   <li>사건 당시의 제목·문구를 확정한다.</li>
     *   <li>알림 행을 저장한다.</li>
     * </ol>
     * <p><b>호출하는 곳</b>
     * <ul>
     *   <li>{@code MatchingEngine.match}: 체결마다 매수자·매도자 각각</li>
     *   <li>{@code EventIngestService}: FT 처리 뒤 경기 종료 알림</li>
     *   <li>{@code FixtureSettlementService}: 경기 정산 뒤 배당 지급 알림</li>
     *   <li>{@link #send}, {@link #notifyPlayerStatusChanged}: 수신자마다</li>
     * </ul>
     *
     * @param data 생산자가 확정한 수신자·종류·사건 키와 문구 재료
     */
    @Transactional
    public void createNotification(NotificationCreateData data) {
        /*
            1단계: 봇·관리자·탈퇴 회원은 자동 알림 수신 대상에서 제외한다
         */
        Member member = memberRepository.findById(data.memberId()).orElse(null);
        if (member == null || member.getRole() != Role.USER || member.getWithdrawnAt() != null) {
            return;
        }

        /*
            2단계: 회원 설정에서 이 종류를 받는지, 같은 사건 알림이 이미 있는지 확인한다.
                  기존 회원에게 설정 행이 없으면 동일한 기본값을 적용한다.
                  관리자 공지는 설정과 무관하게 받는다
         */
        MemberSettings settings = memberSettingsRepository.findById(data.memberId())
                .orElseGet(() -> new MemberSettings(data.memberId()));

        boolean enabled = switch (data.type()) {
            case TRADE_EXECUTED -> settings.isTradeNotificationEnabled();
            case DIVIDEND_PAID -> settings.isDividendNotificationEnabled();
            case FIXTURE_FINISHED -> settings.isFixtureNotificationEnabled();
            case PLAYER_STATUS_CHANGED -> settings.isPlayerStatusNotificationEnabled();
            case ADMIN_NOTICE -> true;
        };

        if (!enabled || notificationRepository.existsByMemberIdAndTypeAndSourceKey(
                data.memberId(), data.type(), data.sourceKey())) {
            return;
        }

        /*
            3단계: 시간에 따라 낡는 상태 없이 사건 발생 당시의 확정 문구를 만든다.
                  선수가 여럿이면 "보유 선수 N명"으로 묶고, 금액은 unit을 pt로 바꿔 쓴다
         */
        String playerText = data.playerCount() != null && data.playerCount() > 1
                ? "보유 선수 " + data.playerCount() + "명" : data.playerName();
        String title = switch (data.type()) {
            case TRADE_EXECUTED -> "주문 체결";
            case DIVIDEND_PAID -> "경기 배당 지급";
            case FIXTURE_FINISHED -> "경기 종료";
            case PLAYER_STATUS_CHANGED -> "선수 거래 상태 변경";
            case ADMIN_NOTICE -> data.playerName();
        };

        String amountText = data.amountUnit() == null ? ""
                : java.math.BigDecimal.valueOf(data.amountUnit(), 3).stripTrailingZeros().toPlainString() + "pt";
        String message = switch (data.type()) {
            case TRADE_EXECUTED -> data.playerName() + " " + data.detail() + " 주문이 " + amountText + " 체결되었습니다.";
            case DIVIDEND_PAID -> playerText + "의 경기 배당 " + amountText + "가 지급되었습니다.";
            case FIXTURE_FINISHED -> playerText + "의 경기가 종료되었습니다.";
            case PLAYER_STATUS_CHANGED -> data.playerName() + "의 거래 상태가 " + data.detail() + "되었습니다.";
            case ADMIN_NOTICE -> data.detail();
        };

        /*
            4단계: 알림 행을 저장한다
         */
        notificationRepository.save(Notification.builder()
                .memberId(data.memberId())
                .type(data.type())
                .sourceKey(data.sourceKey())
                .title(title)
                .message(message)
                .amountUnit(data.amountUnit())
                .playerCount(data.playerCount())
                .createdAt(clock.instant())
                .build());
    }

    /**
     * 관리자 공지 한 번의 UUID를 전체 수신자에게 공유한다. 자동 알림 설정은 적용하지 않는다.
     * <p>공지 한 번에 사건 키 하나를 쓰므로, 같은 회원이 대상 목록에 두 번 들어 있어도 알림은 한 건만 남는다.
     * <p><b>대상</b>
     * <ul>
     *   <li>{@code ALL}: 탈퇴하지 않은 일반 회원 전체</li>
     *   <li>{@code HOLDERS}: 그 선수를 보유한 회원(예약 매도분 포함)</li>
     *   <li>{@code MEMBER}: 지정한 회원 한 명</li>
     * </ul>
     * <p><b>호출하는 곳</b>: {@code NotificationController.send}({@code POST /api/notifications}, 관리자만).
     *
     * @param request 대상 범위·제목·본문
     */
    @Transactional
    public void send(NotificationSendRequest request) {
        /*
            1단계: 대상 회원 ID만 모은 뒤 공통 생성 경로에서 최종 수신 자격을 확인한다
         */
        List<Long> memberIdList = switch (request.targetType()) {
            case ALL -> memberRepository.findByRoleAndWithdrawnAtIsNull(Role.USER).stream()
                    .map(Member::getId).toList();
            case HOLDERS -> holdingRepository.findHoldersForDividendSnapshot(request.playerId()).stream()
                    .map(com.dfkef.footballstock.market.domain.Holding::getMemberId).toList();
            case MEMBER -> List.of(request.memberId());
        };

        /*
            2단계: 이번 공지의 사건 키 하나로 수신자마다 알림을 만든다
         */
        String sourceKey = UUID.randomUUID().toString();
        for (Long memberId : memberIdList) {
            createNotification(new NotificationCreateData(memberId, NotificationType.ADMIN_NOTICE,
                    sourceKey, request.title(), null, null, request.message()));
        }

        log.info("Admin notice sent. targetType={}, candidateCount={}, sourceKey={}",
                request.targetType(), memberIdList.size(), sourceKey);
    }

    /**
     * 실제 상태가 바뀐 선수의 현재 보유자에게 동일 사건 키로 알린다.
     * <p><b>호출하는 곳</b>: {@code ListingService.changeTradingStatus}(실제 상태 전환 시).
     *
     * @param status 변경된 선수 거래 상태
     */
    @Transactional
    public void notifyPlayerStatusChanged(long playerId, String playerName, PlayerStatus status) {
        // 예약 매도분도 아직 보유 중인 주식이므로 대상에 포함한다.
        List<Long> memberIdList = holdingRepository.findHoldersForDividendSnapshot(playerId)
                .stream()
                .map(com.dfkef.footballstock.market.domain.Holding::getMemberId)
                .toList();

        String sourceKey = UUID.randomUUID().toString();
        String statusText = switch (status) {
            case LISTED -> "거래 가능으로 변경";
            case SUSPENDED -> "거래 정지로 변경";
        };

        for (Long memberId : memberIdList) {
            createNotification(new NotificationCreateData(memberId, NotificationType.PLAYER_STATUS_CHANGED,
                    sourceKey, playerName, null, null, statusText));
        }

        log.info("Player status notifications created. playerId={}, status={}, holderCount={}",
                playerId, status, memberIdList.size());
    }

    /**
     * 보충 지급은 기존 알림만 합산하고 삭제·수신 거부로 없는 알림을 새로 만들지 않는다.
     * <p>경기 배당 알림은 회원·경기당 한 건이다. 정산이 끝난 경기에 선수 한 명이 뒤늦게 지급되면 새 알림을 만들지 않고
     * 그 경기 알림의 금액과 선수 수에 더한다.
     * <p><b>호출하는 곳</b>: {@code FixtureSettlementService}(정산이 끝난 경기의 선수 보완 지급).
     */
    @Transactional
    public void supplementDividend(long memberId, long fixtureId, long amountUnit) {
        /*
            1단계: 공통 수신 자격과 현재 배당 설정을 확인한다
         */
        Member member = memberRepository.findById(memberId).orElse(null);
        if (member == null || member.getRole() != Role.USER || member.getWithdrawnAt() != null) {
            return;
        }

        MemberSettings settings = memberSettingsRepository.findById(memberId)
                .orElseGet(() -> new MemberSettings(memberId));
        if (!settings.isDividendNotificationEnabled()) {
            return;
        }

        /*
            2단계: 그 경기의 배당 알림이 남아 있으면 금액과 선수 수만 더한다
         */
        notificationRepository.findByMemberIdAndTypeAndSourceKey(
                memberId, NotificationType.DIVIDEND_PAID, Long.toString(fixtureId))
                .ifPresent(notification -> notification.supplementDividend(amountUnit, 1));
    }

    /** 회원의 알림을 최신순으로 반환한다. */
    public List<NotificationResponse> getNotifications(long memberId) {
        return notificationRepository.findByMemberIdOrderByCreatedAtDescIdDesc(memberId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /** 회원이 아직 읽지 않은 알림 수를 반환한다. */
    public long getUnreadCount(long memberId) {
        return notificationRepository.countByMemberIdAndReadAtIsNull(memberId);
    }

    /** 소유권을 확인한 뒤 알림 한 건의 최초 읽음 시각을 기록한다. */
    @Transactional
    public void read(long memberId, long notificationId) {
        Notification notification = requireOwnedNotification(memberId, notificationId);
        notification.markAsRead(clock.instant());
        log.debug("Notification marked as read. memberId={}, notificationId={}", memberId, notificationId);
    }

    /** 소유권을 확인한 뒤 알림 한 건을 실제 삭제한다. */
    @Transactional
    public void delete(long memberId, long notificationId) {
        Notification notification = requireOwnedNotification(memberId, notificationId);
        notificationRepository.delete(notification);
        log.info("Notification deleted. memberId={}, notificationId={}", memberId, notificationId);
    }

    /** 회원이 소유한 알림을 모두 실제 삭제한다. */
    @Transactional
    public void deleteAll(long memberId) {
        notificationRepository.deleteAllByMemberId(memberId);
        log.info("All notifications deleted. memberId={}", memberId);
    }

    private Notification requireOwnedNotification(long memberId, long notificationId) {
        return notificationRepository.findByIdAndMemberId(notificationId, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOTIFICATION_NOT_FOUND));
    }

    private NotificationResponse toResponse(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getType().name(),
                notification.getTitle(),
                notification.getMessage(),
                notification.getAmountUnit(),
                notification.getReadAt(),
                notification.getCreatedAt());
    }
}
