package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.Trade;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 체결({@link Trade}) 저장소 — 최근 체결가·체결 목록·봉 집계 입력을 조회한다. */
public interface TradeRepository extends JpaRepository<Trade, Long> {
    /** 종목·매수/매도 참여 회원·시각으로 체결을 필터링한다. ID 최신순은 호출자가 지정한다. 호출: {@code MarketQueryService.getAdminTrades}. */
    @Query("""
            select trade from Trade trade
            where (:playerId is null or trade.playerId = :playerId)
              and (:memberId is null or trade.buyerId = :memberId or trade.sellerId = :memberId)
              and (:fromInclusive is null or trade.executedAt >= :fromInclusive)
              and (:toExclusive is null or trade.executedAt < :toExclusive)
            """)
    Page<Trade> findAdminTrades(Long playerId, Long memberId,
            Instant fromInclusive, Instant toExclusive, Pageable pageable);
    /** 모멘텀 경계 검사에 필요한 지난 확인 이후의 모든 실제 체결. 호출: {@code BotContextFactory.momentumInput}({@code id}는 마지막 검사 체결 ID). */
    List<Trade> findByPlayerIdAndIdGreaterThanOrderByExecutedAtAscIdAsc(long playerId, long id);

    /** 캐시가 지워진 원래 근거 범위만 재구성한다. 신규 관찰 기간은 늘리지 않는다. 호출: {@code BotContextFactory.momentumInput}(근거 범위 [from, to)의 체결로 봉 종가 재구성). */
    List<Trade> findByPlayerIdAndExecutedAtGreaterThanEqualAndExecutedAtLessThanOrderByExecutedAtAscIdAsc(
            long playerId, Instant from, Instant to);

    /**
     * 최근 체결가 — 밴드 기준가(D16), 시가평가, 시총 표시에 쓴다.
     * 체결 이력이 없으면 호출부에서 상장가로 폴백해야 한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService.placeOrder}(가격 밴드 기준가), {@code PlayerService.getPlayer}(현재가).
     *
     * @param playerId 조회할 선수 ID
     * @return 가장 최근 체결, 없으면 빈 값
     */
    Optional<Trade> findTopByPlayerIdOrderByIdDesc(Long playerId);

    /** 선수의 최근 체결 50건을 최신순(ID 내림차순)으로 읽는다. 호출: {@code MarketQueryService.getRecentTrades}. */
    List<Trade> findTop50ByPlayerIdOrderByIdDesc(Long playerId);

    /** 부분 체결된 매수 주문의 실제 남은 예약액을 복원할 체결 목록을 읽는다. 호출: {@code OrderService}의 취소 경로. */
    List<Trade> findAllByBuyOrderId(Long buyOrderId);

    /**
     * 캔들 재집계 구간의 체결을 실제 체결 시각과 ID 순서로 반환한다.
     * <p>
     * <b>호출하는 곳</b> — {@code CandleAggregator}(최초 백필, 매분 1분봉 재집계).
     *
     * @param from 포함할 시작 시각
     * @param to 제외할 종료 시각
     * @return 구간 안의 체결 목록
     */
    List<Trade> findByExecutedAtGreaterThanEqualAndExecutedAtLessThanOrderByExecutedAtAscIdAsc(
            Instant from,
            Instant to);

    /**
     * 여러 선수의 가장 최근 체결(ID가 가장 큰 행)을 선수당 한 건씩 읽는다. 체결이 없는 선수는 결과에 없다.
     * <p>
     * <b>호출하는 곳</b> — {@code HoldingQueryService}·{@code PortfolioValuationService}(평가 단가), {@code PlayerService}(목록 현재가).
     * 호출부는 빠진 선수를 상장가로 채운다.
     */
    @Query(value = """
        SELECT t.* FROM trade AS t
        JOIN (
            SELECT m.player_id, MAX(m.id) AS max_id
            FROM trade AS m
            WHERE m.player_id IN (:playerIdList)
            GROUP BY m.player_id
        ) AS latest ON t.id = latest.max_id
    """,
    nativeQuery = true)
    List<Trade> findLatestByPlayerIdIn(List<Long> playerIdList);

    /** UTC 오늘 체결 수량을 선수별로 합산한다. */
    @Query("""
            select t.playerId as playerId, sum(t.quantity) as volume
            from Trade t
            where t.playerId in :playerIdList
              and t.executedAt >= :fromInclusive
              and t.executedAt < :toExclusive
            group by t.playerId
            """)
    List<PlayerVolume> findVolumeByPlayerIdInAndExecutedAtBetween(
            List<Long> playerIdList, Instant fromInclusive, Instant toExclusive);

    interface PlayerVolume {
        Long getPlayerId();
        Long getVolume();
    }

}
