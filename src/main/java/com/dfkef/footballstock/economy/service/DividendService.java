package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.repository.DividendEntitlementRepository;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.service.StatScoreCalculator;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 배당 기준일 스냅샷 생성과 정산을 담당한다 (D23, §3.3). */
@Service
@RequiredArgsConstructor
public class DividendService {

    private final PlayerRepository playerRepository;
    private final DividendEntitlementRepository entitlementRepository;
    private final DividendPayoutRepository payoutRepository;
    private final StatScoreCalculator statScoreCalculator;
    private final Clock clock;
    // TODO 5단계: HoldingRepository, AccountTransactionService, MarketConfigService 주입

    /**
     * FT(경기 종료) 이벤트 수신 시 보유 스냅샷을 생성한다 (D23).
     * <p>
     * TODO 5단계 ({@code @Transactional}):
     * <ol>
     *   <li>player 행 {@code FOR UPDATE} — 체결과 같은 락 (D21, 체결 중 보유량과의
     *       스냅샷 경합을 차단)
     *   <li>그 시점 보유자 스냅샷을 {@code dividend_entitlement}에 INSERT (국고 제외)
     * </ol>
     *
     * @param fixtureId 종료된 경기 ID
     * @param playerId  대상 선수 ID
     */
    public void onFullTime(long fixtureId, long playerId) {
        throw new UnsupportedOperationException("TODO 5단계");
    }

    /**
     * 정정 유예 경과 후 배당을 확정·지급한다.
     * <p>
     * TODO 5단계 ({@code @Transactional}):
     * <ol>
     *   <li>{@code existsByFixtureIdAndPlayerId}로 이미 정산됐으면 스킵 (멱등, §5)
     *   <li>{@code player_match_stat} 행을 읽어 {@code Stat}으로 넘겨 S를 계산한다.
     *       이벤트를 직접 집계하지 않는다 — 90분 풀타임 선발은 교체 이벤트가 0건이라
     *       출전 시간을 알 수 없고, 라인업 포지션·팀 실점은 선수 이벤트가 아니다.
     *       VAR 정정은 유예 기간 안에 이 행이 갱신되는 것으로 반영된다
     *   <li>주당 배당 = {@code S × D × w} — {@code w}는 fixture에 스냅샷된 값 중
     *       <b>선수 소속팀 쪽</b>(홈/원정)을 적용한다 (D36). unit 내림,
     *       선수·경기당 1회만 확정한다 (D22)
     *   <li>스냅샷 보유자에게 {@code 주당 배당 × 보유량}을 지급 — {@code DIVIDEND_POOL}
     *       발행 (D14), 잔차는 풀에 귀속
     *   <li>{@code dividend_payout} INSERT + 거래 기록
     * </ol>
     * 유예 종료 후 도착한 정정은 지급에 반영하지 않는다 — 이벤트로만 기록한다 (D23).
     *
     * @param fixtureId 정산할 경기 ID
     * @param playerId  대상 선수 ID
     */
    public void settle(long fixtureId, long playerId) {
        throw new UnsupportedOperationException("TODO 5단계");
    }
}
