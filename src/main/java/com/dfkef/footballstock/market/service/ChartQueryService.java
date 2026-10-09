package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.PriceCandle;
import com.dfkef.footballstock.market.dto.ChartResponse;
import com.dfkef.footballstock.market.dto.LiveCandleSnapshot;
import com.dfkef.footballstock.market.dto.PriceCandleResponse;
import com.dfkef.footballstock.market.repository.PriceCandleRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * DB 확정 봉과 메모리에서 수정 중인 1분봉을 차트 응답으로 조립한다.
 * <p>
 * <b>호출하는 곳</b> — {@code MarketQueryController.getChartInfo}(봉 굵기에 맞춘 기본 기간으로).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChartQueryService {

    /** 미니 그래프 한 줄의 최대 점 수. */
    private static final int SPARKLINE_POINT_COUNT = 12;
    /** 확정 일봉으로 채울 점 수 — 맨 오른쪽 한 점은 현재가 자리라 하나 뺀다. */
    private static final int SPARKLINE_CLOSED_POINT_COUNT = SPARKLINE_POINT_COUNT - 1;

    private final PriceCandleRepository priceCandleRepository;
    private final LiveCandleAggregator liveCandleAggregator;
    private final PlayerRepository playerRepository;
    private final TradeRepository tradeRepository;

    /**
     * 선수·봉 굵기·기간에 맞는 확정 봉과 메모리 봉을 함께 반환한다.
     * 메모리 집계는 1분봉만 보관하므로 다른 봉 굵기의 {@code liveCandles}는 빈 목록이다.
     *
     * @param playerId 조회할 선수 종목 ID
     * @param interval 조회할 봉 굵기
     * @param from 조회 시작 시각
     * @param to 조회 종료 시각
     * @return 확정 봉과 메모리 수정 가능 봉
     */
    public ChartResponse getChart(
            long playerId,
            CandleInterval interval,
            Instant from,
            Instant to
    ) {
        // DB에 저장된 확정 봉을 요청 기간의 시간순으로 조회한다.
        List<PriceCandleResponse> closedCandleList = priceCandleRepository
                .findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
                        playerId,
                        interval,
                        from,
                        to)
                .stream()
                .map(this::toResponse)
                .toList();

        // 실시간 집계 대상인 1분봉만 요청 기간에 맞춰 함께 반환한다.
        List<LiveCandleSnapshot> liveCandleList = interval == CandleInterval.MIN_1
                ? liveCandleAggregator.getSnapshots(playerId).stream()
                        .filter(candle -> !candle.bucketStart().isBefore(from))
                        .filter(candle -> !candle.bucketStart().isAfter(to))
                        .toList()
                : List.of();

        return new ChartResponse(closedCandleList, liveCandleList);
    }

    /**
     * 요청한 선수들의 상장가·최근 확정 일봉·현재가를 입력 ID 순서로 반환한다.
     * <p>
     * 점 순서: (일봉이 11개 미만이면) 상장가 → 확정 일봉 종가(오래된 순) → 현재가. 없는 선수 ID는 결과에서 빠진다.
     * <b>호출하는 곳</b> — {@code MarketQueryController.getSparklines}({@code GET /api/players/sparklines}).
     *
     * @param playerIds 조회할 선수 ID. 중복은 한 번만 반영한다
     * @return 선수별 미니 그래프 점 목록
     */
    public List<ChartResponse.Sparkline> getSparklines(List<Long> playerIds) {
        List<Long> playerIdList = playerIds.stream().distinct().toList();
        if (playerIdList.isEmpty()) {
            return List.of();
        }

        // 종목의 상장가와 최근 체결가를 한 번씩 조회한다. 체결이 없으면 현재가는 상장가다.
        Map<Long, Player> playerMap = playerRepository.findAllById(playerIdList).stream()
                .collect(java.util.stream.Collectors.toMap(Player::getId, player -> player));
        Map<Long, Long> currentPriceMap = new HashMap<>();
        tradeRepository.findLatestByPlayerIdIn(playerIdList)
                .forEach(trade -> currentPriceMap.put(trade.getPlayerId(), trade.getPrice()));

        // 현재가 한 점을 남겨 두고 최근 확정 일봉을 오래된 순서로 묶는다.
        Map<Long, List<Long>> closePriceListMap = new LinkedHashMap<>();
        playerIdList.forEach(playerId -> closePriceListMap.put(playerId, new ArrayList<>()));
        priceCandleRepository.findRecentDailyCloseByPlayerIdIn(
                        playerIdList, SPARKLINE_CLOSED_POINT_COUNT)
                .forEach(row -> closePriceListMap.get(row.getPlayerId()).add(row.getClosePrice()));

        // 초기에는 상장가를 왼쪽에 두고, 현재가는 항상 맨 오른쪽에 둔다.
        return playerIdList.parallelStream()
                .filter(playerMap::containsKey)
                .map(playerId -> {
                    Player player = playerMap.get(playerId);
                    List<Long> priceList = new ArrayList<>(closePriceListMap.get(playerId));
                    if (priceList.size() < SPARKLINE_CLOSED_POINT_COUNT) {
                        priceList.addFirst(player.getListingPrice());
                    }
                    priceList.add(currentPriceMap.getOrDefault(playerId, player.getListingPrice()));
                    return new ChartResponse.Sparkline(playerId, List.copyOf(priceList));
                })
                .toList();
    }

    private PriceCandleResponse toResponse(PriceCandle candle) {
        return new PriceCandleResponse(
                candle.getBucketStart(),
                candle.getOpenPrice(),
                candle.getHighPrice(),
                candle.getLowPrice(),
                candle.getClosePrice(),
                candle.getVolume());
    }
}
