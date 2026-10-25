package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.user.service.NotificationService;
import com.dfkef.footballstock.user.dto.NotificationCreateData;
import com.dfkef.footballstock.user.domain.NotificationType;
import java.util.TreeMap;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayerId;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballMatchStatProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballRequestLimitException;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.FixtureSnapshot;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.PlayerMatchStatId;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 종료 처리와 실제 지급 사이의 정정 유예를 관리하고 배당을 확정한다 (D23).
 * <p>
 * {@link EventIngestService#onFullTime(long)}은 FT 보유량과 계산 가능한 가계산을 함께 저장한다.
 * 이 서비스는 {@code settlement_grace_minutes}가 지난 {@code FINISHED} 경기를 찾아,
 * 정산 직전 마지막 확인({@link #finalCheck})으로 덮은 선수 스탯으로 지급한 뒤 {@code SETTLED}로 닫는다.
 * 마지막 확인은 API-Football 경기만 하며, 수기·리플레이 경기는 DB에 있는 스탯 그대로 지급한다.
 * {@code SETTLEMENT_HELD} 경기는 조회 대상에서 빠지므로 관리자가 검토를 마칠 때까지
 * 자동 지급되지 않는다.
 * <p>
 * <b>호출하는 곳</b> — {@code FixtureSettlementScheduler.tick}({@code findDueFixtureIds}·{@code finalCheck}·{@code settleFixture}),
 * {@code AdminFixtureController}({@code holdSettlement}·{@code releaseSettlementHold}·{@code supplementPlayer}).
 * {@code cancelSettlement}는 관리자 경기 API에서 호출한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FixtureSettlementService {

    /** 정정 유예(분) 설정 키 — FT 처리 시각으로부터 이 시간이 지나야 최종 배당을 계산한다. */
    private static final String SETTLEMENT_GRACE_MINUTES = "settlement_grace_minutes";

    /** 정산 직전 마지막 확인을 하는 경기 공급자. 수기·리플레이는 확인 없이 정산한다. */
    private static final String API_FOOTBALL = "API_FOOTBALL";

    private final FixtureRepository fixtureRepository;
    private final FixtureListedPlayerRepository fixtureListedPlayerRepository;
    private final PlayerRepository playerRepository;
    private final PlayerMatchStatRepository playerMatchStatRepository;
    private final DividendService dividendService;
    private final MarketConfigService marketConfigService;
    private final ApiFootballFixtureProvider fixtureProvider;
    private final ApiFootballMatchStatProvider matchStatProvider;
    private final ApiFootballEventProvider eventProvider;
    private final StatIngestService statIngestService;
    private final APIbasedSyncService apiBasedSyncService;
    private final FeedAdminAlertService adminAlertService;
    private final TransactionTemplate transactionTemplate;
    private final NotificationService notificationService;
    private final Clock clock;

    /**
     * 현재 시각에서 정정 유예를 뺀 시각보다 먼저 종료된 {@code FINISHED} 경기를 찾는다.
     * <p>
     * 보류 중이거나 이미 정산된 경기는 상태 조건에서 제외된다.
     *
     * @return 정산할 경기 ID 목록
     */
    @Transactional(readOnly = true)
    public List<Long> findDueFixtureIds() {
        Duration settlementGrace = Duration.ofMinutes(
                marketConfigService.getLong(SETTLEMENT_GRACE_MINUTES));

        return fixtureRepository
                .findByStatusAndFinishedAtBefore(
                        FixtureStatus.FINISHED, clock.instant().minus(settlementGrace))
                .stream()
                .map(Fixture::getId)
                .toList();
    }

    /**
     * 정산 직전 마지막 확인 — API-Football 경기의 스탯·이벤트를 한 번 더 받아 DB를 최종본으로 덮는다.
     * <p>
     * 수기·리플레이 경기는 확인 없이 바로 정산 가능으로 돌려준다. API 경기는
     * {@code /fixtures?ids=}를 한 번에 부른 뒤 경기 하나를 트랜잭션 하나로 처리하고,
     * 응답 상태가 {@code FINISHED}가 아니거나 스탯이 비어 있으면 아무것도 저장하지 않는다.
     * 한도 정지 중이거나 요청 한도에 걸리면 API 경기는 이번 틱에 정산하지 않는다.
     * odds가 없는 경기는 공급자와 상관없이 정산하지 않고 보류로 바꾼다. 그 밖의 {@link Fixture} 엔티티는 바꾸지 않는다.
     *
     * @param fixtureIdList 정정 유예가 끝난 경기 ID 목록
     * @return 이번 틱에 정산해도 되는 경기 ID
     */
    public Set<Long> finalCheck(List<Long> fixtureIdList) {

        /*
            1단계: FINISHED 경기만 남기고, odds가 없는 경기는 보류로 넘긴다.
                  수기·리플레이는 마지막 확인 없이 정산 가능으로 넣는다
         */

        // 바로 정산 가능한 경기 목록
        Set<Long> settleableFixtureIdSet = new LinkedHashSet<>();

        // 확인해야하는 경기 목록
        List<Fixture> apiFixtureList = new ArrayList<>();

        fixtureRepository.findAllById(fixtureIdList).forEach(fixture -> {
            if (fixture.getStatus() != FixtureStatus.FINISHED) {
                return;
            }
            // 난이도 w를 정할 odds가 없으면 배당을 계산할 수 없으므로 관리자가 판단하도록 보류한다.
            if (fixture.getOddsSnapshottedAt() == null) {
                try {
                    transactionTemplate.executeWithoutResult(status -> holdFixtureWithoutOdds(fixture.getId()));
                } catch (RuntimeException exception) {
                    log.warn("Holding fixture without odds failed. fixtureId={}", fixture.getId(), exception);
                }
                return;
            }
            if (API_FOOTBALL.equals(fixture.getProvider())) {
                apiFixtureList.add(fixture);
            } else {
                settleableFixtureIdSet.add(fixture.getId());
            }
        });
        if (apiFixtureList.isEmpty()) {
            return settleableFixtureIdSet;
        }

        /*
            2단계: 한도 정지 중이면 API 경기는 확인도 정산도 건너뛴다
         */
        if (apiBasedSyncService.isRequestLimitPaused()) {
            log.warn("Final check skipped for API-Football fixtures; request limit paused. fixtureIds={}",
                    apiFixtureList.stream().map(Fixture::getId).toList());
            return settleableFixtureIdSet;
        }

        /*
            3단계: 대상 API 경기를 한 번에 조회한다. 20개 묶음은 fetchByIds가 한다
         */
        Map<String, FixtureSnapshot> snapshotMap;
        try {
            snapshotMap = fixtureProvider.fetchByIds(
                    apiFixtureList.stream().map(Fixture::getExternalFixtureId).toList());
        } catch (ApiFootballRequestLimitException exception) {
            apiBasedSyncService.pauseForRequestLimit(exception);
            return settleableFixtureIdSet;
        }

        /*
            4단계: 경기 하나 = 트랜잭션 하나. 한 경기의 실패가 다른 경기를 막지 않는다
         */
        for (Fixture fixture : apiFixtureList) {
            FixtureSnapshot snapshot = snapshotMap.get(fixture.getExternalFixtureId());
            if (snapshot == null) {
                log.warn("Final check response is missing the fixture. fixtureId={}, externalFixtureId={}",
                        fixture.getId(), fixture.getExternalFixtureId());
                continue;
            }
            try {
                Boolean confirmed = transactionTemplate.execute(status ->
                        finalCheckFixture(fixture.getId(), snapshot));
                if (Boolean.TRUE.equals(confirmed)) {
                    settleableFixtureIdSet.add(fixture.getId());
                }
            } catch (RuntimeException exception) {
                log.warn("Final check failed. fixtureId={}", fixture.getId(), exception);
            }
        }
        return settleableFixtureIdSet;
    }

    /**
     * 종료된 경기의 자동 배당 정산을 관리자 검토가 끝날 때까지 보류한다.
     * <p>
     * <b>호출하는 곳</b> — {@code AdminFixtureController.holdSettlement}.
     *
     * @param fixtureId 보류할 내부 경기 ID
     */
    @Transactional
    public void holdSettlement(long fixtureId) {
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        fixture.holdSettlement();
    }

    /**
     * 보류된 경기를 다시 {@code FINISHED}로 돌려 자동 정산 대상에 포함한다.
     * <p>
     * 기존 {@code finishedAt}을 유지하므로 이미 유예가 지났다면 다음 정산 회차에서
     * 바로 처리될 수 있다.
     * <p>
     * <b>호출하는 곳</b> — {@code AdminFixtureController.releaseSettlementHold}.
     *
     * @param fixtureId 보류를 해제할 내부 경기 ID
     */
    @Transactional
    public void releaseSettlementHold(long fixtureId) {
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        fixture.releaseSettlementHold();
    }

    /**
     * 보류 중인 경기의 배당을 영구히 취소한다.
     * <p>
     * 취소한 경기는 보류 해제·자동 정산 어느 경로로도 다시 정산 대상이 되지 않는다.
     * <p>
     * <b>호출하는 곳</b> — {@code AdminFixtureController.cancelSettlement}.
     *
     * @param fixtureId 배당을 취소할 내부 경기 ID
     */
    @Transactional
    public void cancelSettlement(long fixtureId) {
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        fixture.cancelSettlement();
    }

    /**
     * 종료 경기에서 빠진 선수 한 명만 명단과 배당 처리에 보완한다.
     * <p>
     * 완료 시각이 있는 지급 결과는 유지한다. 저장 스탯을 확인한 뒤 새 명단 선수만 수량을 준비한다.
     * 기존 명단의 빈 수량도 FT 보유자 0명으로 보존하고 가계산만 갱신한다.
     * {@code FINISHED}와 {@code SETTLEMENT_HELD}는 이후 기존 경기 정산을 기다리고,
     * {@code SETTLED}는 이 선수만 즉시 지급한다.
     * <p>
     * <b>호출하는 곳</b> — {@code AdminFixtureController.supplementPlayer}({@code POST /api/admin/fixtures/{fixtureId}/players/{playerId}/supplement}).
     *
     * @param fixtureId 보완할 내부 경기 ID
     * @param playerId 보완할 내부 선수 ID
     * @param teamSide 해당 경기에서 선수의 홈·원정 구분
     */
    @Transactional
    public void supplementPlayer(long fixtureId, long playerId, MatchSide teamSide) {

        /*
            1단계: 경기 행을 잠그고 보완 가능한 종료 상태인지 확인한다
         */
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        if (fixture.getStatus() != FixtureStatus.FINISHED
                && fixture.getStatus() != FixtureStatus.SETTLEMENT_HELD
                && fixture.getStatus() != FixtureStatus.SETTLED) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        /*
            2단계: 이미 지급된 선수는 명단·스탯·지급 결과를 그대로 둔다
         */
        if (dividendService.isPlayerSettled(fixtureId, playerId)) {
            log.info("Fixture player supplement skipped: already settled. fixtureId={}, playerId={}",
                    fixtureId, playerId);
            return;
        }
        if (teamSide == null) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }
        if (!playerRepository.existsById(playerId)) {
            throw new BusinessException(ErrorCode.PLAYER_NOT_FOUND);
        }

        /*
            3단계: 명단에 없을 때만 관리자가 지정한 홈·원정으로 선수 한 명을 추가한다
         */
        FixtureListedPlayerId listedPlayerId = new FixtureListedPlayerId(fixtureId, playerId);
        boolean addedToRoster = !fixtureListedPlayerRepository.existsById(listedPlayerId);
        if (addedToRoster) {
            long externalTeamId = resolveExternalTeamId(fixture, teamSide);

            fixtureListedPlayerRepository.save(FixtureListedPlayer.builder()
                    .fixtureId(fixtureId)
                    .playerId(playerId)
                    .teamSide(teamSide)
                    .externalTeamId(externalTeamId)
                    .build());
        }

        /*
            4단계: 기존 저장 스탯 없이는 지급 준비나 지급을 진행하지 않는다
         */
        PlayerMatchStatId playerMatchStatId = new PlayerMatchStatId(fixtureId, playerId);
        if (!playerMatchStatRepository.existsById(playerMatchStatId)) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        /*
            5단계: 새 명단 선수만 수량을 준비한다. 기존 명단의 빈 수량도 FT 보유자 0명으로 보존한다
         */
        log.info("Fixture player supplement prepared. fixtureId={}, playerId={}, teamSide={}, addedToRoster={}, status={}",
                fixtureId, playerId, teamSide, addedToRoster, fixture.getStatus());
        if (addedToRoster) {
            dividendService.onFullTime(fixtureId, playerId);
        } else {
            dividendService.refreshProvisionalDividend(fixtureId, playerId);
        }

        /*
            6단계: 이미 경기 정산이 끝났다면 보완한 선수 한 명만 지급한다
         */
        if (fixture.getStatus() == FixtureStatus.SETTLED) {
            Map<Long, Long> paidAmounts = dividendService.settle(fixtureId, playerId);
            log.info("Fixture player supplement paid. fixtureId={}, playerId={}, recipientCount={}",
                    fixtureId, playerId, paidAmounts.size());
            // 정산 완료 뒤 추가 지급은 남아 있는 경기 배당 알림에만 합산한다.
            for (Map.Entry<Long, Long> entry : paidAmounts.entrySet()) {
                notificationService.supplementDividend(entry.getKey(), fixtureId, entry.getValue());
            }
        }
    }

    /**
     * 경기 하나의 배당을 확정하고 {@code SETTLED}로 닫는다.
     * <p>
     * 경기 단위 한 트랜잭션이다 — 선수 한 명이라도 실패하면 그 경기 전체가 롤백되고
     * 상태가 {@code FINISHED}로 남아 다음 틱에 다시 시도된다.
     * UNIQUE는 결과 행 중복을 막고, 지급 중복은 경기 잠금 안의 완료 재확인과 지급 트랜잭션으로 막는다.
     * <p>
     * <b>호출하는 곳</b> — {@code FixtureSettlementScheduler.tick}({@code finalCheck}를 통과한 경기만).
     *
     * @param fixtureId 정산할 경기 ID
     */
    @Transactional
    public void settleFixture(long fixtureId) {

        /*
            1단계: 정산 대상인지 확인한다 (SETTLEMENT_HELD·SETTLED면 지급하지 않는다)
         */
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        // SETTLEMENT_HELD를 포함해 FINISHED가 아닌 경기는 지급하지 않는다.
        if (fixture.getStatus() != FixtureStatus.FINISHED) {
            return;
        }

        /*
            2단계: 배당 대상 명단을 선수 id 오름차순으로 읽는다.
                   결장자도 명단에 있어야 0점 배당까지 확정된다 (D26)
         */
        List<Long> playerIdList = fixtureListedPlayerRepository
                .findByFixtureIdOrderByPlayerIdAsc(fixtureId)
                .stream()
                .map(FixtureListedPlayer::getPlayerId)
                .toList();

        /*
            3단계: 선수별로 최종 배당을 지급한다.
                   선수 락을 순서대로 잡아야 해서 병렬로 돌리지 않는다.
                   실제로 지급된 금액만 회원별로 더하고, 선수 수와 첫 선수 이름도 함께 모은다
         */
        Map<Long, Long> memberAmounts = new TreeMap<>();
        Map<Long, Integer> memberPlayerCounts = new TreeMap<>();
        Map<Long, String> memberPlayerNames = new TreeMap<>();

        for (Long playerId : playerIdList) {
            Map<Long, Long> paidAmounts = dividendService.settle(fixtureId, playerId);
            if (paidAmounts.isEmpty()) {
                continue;
            }

            String playerName = playerRepository.findById(playerId).orElseThrow(
                    () -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND)).getName();

            for (Map.Entry<Long, Long> entry : paidAmounts.entrySet()) {
                memberAmounts.merge(entry.getKey(), entry.getValue(), Math::addExact);
                memberPlayerCounts.merge(entry.getKey(), 1, Math::addExact);
                memberPlayerNames.putIfAbsent(entry.getKey(), playerName);
            }
        }

        /*
            4단계: 모든 선수의 실제 지급이 끝난 뒤 회원·경기당 한 건을 같은 트랜잭션에 저장한다
         */
        for (Map.Entry<Long, Long> entry : memberAmounts.entrySet()) {
            notificationService.createNotification(new NotificationCreateData(
                    entry.getKey(), NotificationType.DIVIDEND_PAID, Long.toString(fixtureId),
                    memberPlayerNames.get(entry.getKey()), memberPlayerCounts.get(entry.getKey()),
                    entry.getValue(), null));
        }

        /*
            5단계: 경기를 정산 완료로 닫는다
         */
        fixture.markSettled();
        log.info("Fixture settled. fixtureId={}, players={}", fixtureId, playerIdList.size());
    }

    /*
        PRIVATE
     */

    /**
     * 경기 하나를 잠근 뒤 상태를 다시 확인하고 최종 스탯·이벤트를 저장한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #finalCheck} 4단계(경기마다 {@code transactionTemplate} 트랜잭션 하나).
     *
     * @param fixtureId 확인할 내부 경기 ID
     * @param snapshot {@code /fixtures?ids=} 응답 한 건
     * @return 스탯과 이벤트를 모두 덮어 정산해도 되면 {@code true}
     */
    private boolean finalCheckFixture(long fixtureId, FixtureSnapshot snapshot) {
        // API 조회 중 보류·정산될 수 있으므로 저장 직전에 경기 행을 잠그고 FINISHED를 다시 확인한다.
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId).orElse(null);
        if (fixture == null || fixture.getStatus() != FixtureStatus.FINISHED) {
            return false;
        }

        // 응답이 FT가 아니면 저장 없이 관리자에게 알리고 정산하지 않는다.
        if (snapshot.status() != FixtureStatus.FINISHED) {
            adminAlertService.alert(
                    "Final check found a fixture that is not finished; settlement skipped. fixtureId={}, status={}",
                    fixture.getId(), snapshot.status());
            return false;
        }

        // 빈 스탯 목록을 저장하면 명단 전원이 결장 0점이 되므로 저장 없이 실패로 본다.
        List<StatLine> statLineList = matchStatProvider.normalize(fixture, snapshot.playerStatListNode());
        if (statLineList.isEmpty()) {
            log.warn("Final check received no player stats; nothing saved. fixtureId={}", fixture.getId());
            return false;
        }

        // 최종 스탯으로 FT 때 행을 덮고, 정정 이벤트를 supersede 체인으로 저장한다.
        statIngestService.ingest(fixture.getId(), statLineList);
        eventProvider.ingestSnapshot(fixture.getId(), snapshot.eventListNode());
        return true;
    }

    /**
     * odds 없이 유예가 끝난 경기를 잠근 뒤 보류하고 관리자에게 알린다.
     * <p>
     * <b>호출하는 곳</b> — {@link #finalCheck} 1단계.
     *
     * @param fixtureId 보류할 내부 경기 ID
     */
    private void holdFixtureWithoutOdds(long fixtureId) {
        // 조회한 뒤 관리자가 odds를 넣었거나 상태를 바꿨을 수 있으므로 잠근 뒤 다시 확인한다.
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId).orElse(null);
        if (fixture == null
                || fixture.getStatus() != FixtureStatus.FINISHED
                || fixture.getOddsSnapshottedAt() != null) {
            return;
        }

        fixture.holdSettlement();
        adminAlertService.alert("Settlement held because the fixture has no odds. fixtureId={}", fixtureId);
    }

    /**
     * 관리자가 고른 홈·원정을 경기의 외부 팀 번호로 바꾼다.
     * <p>
     * <b>호출하는 곳</b> — {@link #supplementPlayer} 3단계.
     *
     * @param fixture 홈·원정 외부 팀 번호를 가진 경기
     * @param teamSide 관리자가 지정한 선수의 홈·원정 구분
     * @return 해당 쪽의 API-Football 팀 번호
     */
    private long resolveExternalTeamId(Fixture fixture, MatchSide teamSide) {
        Long externalTeamId = switch (teamSide) {
            case HOME -> fixture.getHomeExternalTeamId();
            case AWAY -> fixture.getAwayExternalTeamId();
        };
        if (externalTeamId == null) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }
        return externalTeamId;
    }
}
