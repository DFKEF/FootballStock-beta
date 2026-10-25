package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.economy.domain.DividendEntitlement;
import com.dfkef.footballstock.economy.repository.DividendEntitlementRepository;
import com.dfkef.footballstock.user.service.NotificationService;
import com.dfkef.footballstock.user.dto.NotificationCreateData;
import com.dfkef.footballstock.user.domain.NotificationType;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import com.dfkef.footballstock.feed.provider.dto.NormalizedEvent;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.ArrayList;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 모든 provider의 선수 이벤트와 경기 종료 신호를 내부 저장·배당 준비 흐름으로 연결한다.
 * <p>
 * 선수 이벤트는 중복과 정정 관계를 처리해 타임라인에 저장한다. 경기 종료 신호는
 * {@code FINISHED} 전이와 선수별 보유량 스냅샷 생성까지만 수행한다. 실제 배당 지급은
 * 정정 유예가 지난 뒤 {@link FixtureSettlementService}가 담당한다.
 * <p>
 * <b>호출하는 곳</b>
 * <ul>
 *   <li>{@code ingest}: {@code ApiFootballEventProvider}, {@code ReplayProvider.tick}, {@code ManualProvider}</li>
 *   <li>{@code onFullTime}: {@code LiveEventPollingScheduler.pollFixture}(API FT), {@code ReplayProvider.tick}(재생 끝),
 *       {@code AdminManualFeedController.finishFixture}(수기 FT)</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventIngestService {

    private final PlayerMatchEventRepository eventRepository;
    private final FixtureRepository fixtureRepository;
    private final PlayerRepository playerRepository;
    private final FixtureRosterService fixtureRosterService;
    private final DividendService dividendService;
    private final DividendEntitlementRepository entitlementRepository;
    private final NotificationService notificationService;
    private final Clock clock;

    /**
     * 정규화된 이벤트 하나를 수신·저장한다.
     * <p>
     * 저장 순서:
     * <ol>
     *   <li>{@code UNIQUE(provider, external_event_id)} 중복이면 무시 (§5 멱등성)
     *   <li>{@code supersedesExternalEventId}를 내부 id로 해석해 체인을 연결한다
     *       (VAR 취소 등)
     *   <li>{@code externalPlayerId}로 {@code Player.externalPlayerId}를 조회해
     *       상장 종목과 연결한다 (D48). 조회에 실패해도 이벤트를 버리거나 수집을
     *       실패시키지 않고 {@code player = null}로 저장한다 —
     *       {@code externalPlayerId}·{@code playerName}은 경기 당시 스냅샷이라 그대로 남는다
     *   <li>INSERT ({@code receivedAt}은 주입된 {@link Clock}으로)
     * </ol>
     * FT 판정은 이 메서드가 하지 않는다 — {@link NormalizedEvent}는 선수 이벤트라
     * "경기가 끝났다"를 표현할 수 없다. FT는 {@link #onFullTime}이 별도로 받는다.
     *
     * @param event provider가 정규화해 넘긴 이벤트
     */
    @Transactional
    public void ingest(NormalizedEvent event) {

        /*
            1단계: 이미 저장되어 있다면 무시
         */
        if(eventRepository.existsByProviderAndExternalEventId(event.provider(), event.externalEventId())) {
            log.debug("Duplicate event ignored. provider={}, externalEventId={}",
                    event.provider(), event.externalEventId());
            return;
        }

        /*
            2단계: supersedesExternalEventId를 내부 id로 해석해 체인을 연결한다
         */
        int version = 1;

        // 정정 대상을 찾지 못하면(아직 저장 전이거나 키가 다름) 연결 없이 version 1로 저장한다.
        PlayerMatchEvent superEvent = event.supersedesExternalEventId() == null
                ? null
                : eventRepository.findByProviderAndExternalEventId(
                        event.provider(), event.supersedesExternalEventId()).orElse(null);

        if(superEvent != null) {
            version = superEvent.getVersion() + 1;
        }

        /*
            3단계: externalPlayerId로 Player.externalPlayerId를 조회해 상장 종목과 연결한다
         */
        Fixture fixture = event.fixtureId() == null
                ? null
                : fixtureRepository.findById(event.fixtureId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));
        Player player = event.externalPlayerId() == null
                ? null
                : playerRepository.findByExternalPlayerId(event.externalPlayerId()).orElse(null);

        /*
            4단계: INSERT
         */

        PlayerMatchEvent savedEvent = eventRepository.save(PlayerMatchEvent.builder()
                .provider(event.provider())
                .externalEventId(event.externalEventId())
                .fixture(fixture)
                .externalPlayerId(event.externalPlayerId())
                .externalTeamId(event.externalTeamId())
                .player(player)
                .playerName(event.playerName())
                .eventType(event.eventType())
                .minute(event.minute())
                .version(version)
                .supersedesEvent(superEvent)
                .receivedAt(clock.instant())
                .build());
        log.info("Match event ingested. eventId={}, provider={}, externalEventId={}, fixtureId={}",
                savedEvent.getId(), event.provider(), event.externalEventId(), event.fixtureId());
    }

    /**
     * 경기 종료(FT) 신호를 수신한다 — 배당 파이프라인의 방아쇠.
     * <p>
     * 선수 이벤트({@code ingest})와 경기 상태 전이는 다른 채널이다. provider별 호출원:
     * Replay는 픽스처 JSON의 마지막에서, Manual은 관리자 FT 엔드포인트에서,
     * API-Football은 {@link LiveEventPollingScheduler}가 종료 상태를 확인했을 때 호출한다.
     * <p>
     * 종료 처리 순서:
     * <ol>
     *   <li>{@code fixture.status = FINISHED} (이미 FINISHED이거나 정산 보류 중이면 무시 —
     *       FT 신호도 중복 수신될 수 있다)
     *   <li>대상 선수 열거 — 경기 전에 확정한 {@code fixture_listed_player} 명단
     *       (이벤트가 없거나 결장한 선수도 포함)
     *   <li>선수 <b>id 오름차순</b>으로 각 선수 락을 잡고
     *       {@code DividendService.onFullTime(fixtureId, playerId)}를 순차 호출
     *       (보유 스냅샷 생성, D23) — 순서 고정은 데드락 방지
     *   <li>FT 수량을 받은 회원마다 경기 종료 알림을 경기당 한 건 만든다
     *       ({@code NotificationService.createNotification}, 같은 트랜잭션)
     * </ol>
     * <p>
     * 이 메서드는 실제 배당금을 지급하지 않는다. 여기서 확정한 보유량 스냅샷을
     * {@link FixtureSettlementService}가 정정 유예 만료 뒤 사용한다.
     * <p>
     * 기준 시각 규칙: 배당락(D23)의 기준은 실제 경기 종료 시각이 아니라
     * <b>이 메서드가 종료 신호를 처리한 시각</b>이다. FT 신호가 늦게 도착하면 그 사이
     * 매수자도 배당 대상에 포함된다 — 수신 지연을 소급 차단할 방법은 없고(그 거래
     * 자체는 정당한 체결), 지연을 줄이는 것은 provider의 품질 문제로 다룬다.
     *
     * @param fixtureId 종료된 경기 ID
     */
    @Transactional
    public void onFullTime(long fixtureId) {

        /*
            1단계: 경기 행을 잠그고 FINISHED로 바꾼다 (이미 종료 처리됐으면 무시)
         */
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        if (fixture.getStatus() == FixtureStatus.FINISHED
                || fixture.getStatus() == FixtureStatus.SETTLEMENT_HELD
                || fixture.getStatus() == FixtureStatus.SETTLED
                || fixture.getStatus() == FixtureStatus.SETTLEMENT_CANCELED) {
            return;
        }

        fixture.finish(clock.instant());

        /*
            2단계: 경기 전에 확정한 상장 선수 명단을 id 오름차순으로 열거한다
         */
        List<Long> playerIdList = fixtureRosterService.findRoster(fixtureId).stream()
                .map(FixtureListedPlayer::getPlayerId)
                .sorted()
                .toList();

        /*
            3단계: 선수별로 보유 스냅샷을 만든다 (D23)
                   선수 락을 순서대로 잡아야 해서 병렬로 돌리지 않는다
         */
        playerIdList.forEach(playerId -> dividendService.onFullTime(fixtureId, playerId));

        /*
            4단계: 저장된 FT 수량의 수신자만 회원별로 모아 경기당 한 건을 생성한다.
                   한 회원이 이 경기 선수를 여럿 가졌으면 첫 선수 이름과 선수 수로 묶는다
         */
        Map<Long, List<String>> memberPlayerNames = new TreeMap<>();
        for (Long playerId : playerIdList) {
            List<DividendEntitlement> entitlementList =
                    entitlementRepository.findByFixtureIdAndPlayerId(fixtureId, playerId);
            for (DividendEntitlement entitlement : entitlementList) {
                memberPlayerNames.computeIfAbsent(entitlement.getMember().getId(), key -> new ArrayList<>())
                        .add(entitlement.getPlayer().getName());
            }
        }

        for (Map.Entry<Long, List<String>> entry : memberPlayerNames.entrySet()) {
            List<String> playerNames = entry.getValue();
            notificationService.createNotification(new NotificationCreateData(
                    entry.getKey(), NotificationType.FIXTURE_FINISHED, Long.toString(fixtureId),
                    playerNames.getFirst(), playerNames.size(), null, null));
        }

        log.info("Fixture full-time processing completed. fixtureId={}, listedPlayerCount={}",
                fixtureId, playerIdList.size());
    }
}
