package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 정정 유예가 끝난 경기의 배당을 확정하고 경기를 {@code SETTLED}로 닫는다 (D23).
 * <p>
 * FT 시점의 {@code EventIngestService.onFullTime}이 보유 스냅샷까지만 만들고 멈추는 이유는
 * VAR 정정이 유예 안에 스탯 라인을 덮기 때문이다 (§5.6). 그 유예가 지난 뒤 최종 스탯으로
 * 실제 지급을 하는 것이 여기다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FixtureSettlementService {

    /** 정정 유예(분) 설정 키 — FT 처리 시각으로부터 이 시간이 지나야 최종 배당을 계산한다. */
    private static final String SETTLEMENT_GRACE_MINUTES = "settlement_grace_minutes";

    private final FixtureRepository fixtureRepository;
    private final FixtureListedPlayerRepository fixtureListedPlayerRepository;
    private final DividendService dividendService;
    private final MarketConfigService marketConfigService;
    private final Clock clock;

    /**
     * 유예가 만료된 정산 대상 경기를 찾는다.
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

    /** 종료된 경기의 배당 정산을 보류한다. */
    @Transactional
    public void holdSettlement(long fixtureId) {
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        fixture.holdSettlement();
    }

    /** 보류된 경기를 다시 자동 정산 대상인 종료 상태로 돌린다. */
    @Transactional
    public void releaseSettlementHold(long fixtureId) {
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        fixture.releaseSettlementHold();
    }

    /**
     * 경기 하나의 배당을 확정하고 {@code SETTLED}로 닫는다.
     * <p>
     * 경기 단위 한 트랜잭션이다 — 선수 한 명이라도 실패하면 그 경기 전체가 롤백되고
     * 상태가 {@code FINISHED}로 남아 다음 틱에 다시 시도된다. 이미 지급된 선수는
     * {@code dividend_payout}의 {@code UNIQUE(fixture_id, player_id)}가 막으므로
     * 재시도해도 이중 지급이 되지 않는다.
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
                   선수 락을 순서대로 잡아야 해서 병렬로 돌리지 않는다
         */
        playerIdList.forEach(playerId -> dividendService.settle(fixtureId, playerId));

        /*
            4단계: 경기를 정산 완료로 닫는다
         */
        fixture.markSettled();
        log.info("Fixture settled. fixtureId={}, players={}", fixtureId, playerIdList.size());
    }
}
