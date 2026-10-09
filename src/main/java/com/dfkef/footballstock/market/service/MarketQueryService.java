package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.dto.OrderbookResponse;
import com.dfkef.footballstock.market.dto.TradeResponse;
import com.dfkef.footballstock.market.dto.AdminTradeResponse;
import com.dfkef.footballstock.market.domain.Trade;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.OrderRepository.OrderBookLevel;
import com.dfkef.footballstock.market.repository.TradeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 시장 화면에 필요한 호가창·최근 체결·현재 수수료율을 조회 응답으로 조립한다.
 * <p>
 * 각 리포지토리가 조회 대상의 필터링·집계·정렬을 담당하고, 이 서비스는 조회 결과를
 * API 응답 DTO로 변환한다. 주문·체결·보유 상태를 변경하지 않으며 조회 과정에서
 * 비관적 락을 획득하지 않는다.
 * <p>
 * 의존성별 역할:
 * <ul>
 *   <li>{@link OrderRepository}: 선수별 상위 매수·매도 호가 조회</li>
 *   <li>{@link TradeRepository}: 선수별 최근 체결 조회</li>
 *   <li>{@link MarketConfigService}: 현재 주문 수수료율 조회</li>
 * </ul>
 * <p>
 * <b>호출하는 곳</b> — {@code MarketQueryController}, {@code AdminPlayerController}.
 */
@Service
@RequiredArgsConstructor
public class MarketQueryService {

    private final OrderRepository orderRepository;
    private final TradeRepository tradeRepository;
    private final MarketConfigService marketConfigService;
    private final Clock clock;

    /**
     * 관리자 필터를 적용한 체결 페이지를 ID 최신순으로 조회한다.
     * 참여 회원은 매수자 또는 매도자 어느 쪽이든 포함된다. 시각 범위는 시작 포함·종료 미포함이며
     * 한쪽 경계만 지정할 수 있다. 페이지는 0부터 시작하고 크기는 1~100이다.
     * <p><b>호출하는 곳</b>: {@code MarketQueryController.getTrades}({@code GET /api/admin/trades}).
     *
     * @param playerId 종목 조건, 없으면 null
     * @param memberId 참여 회원 조건, 없으면 null
     * @param from 포함할 시작 시각
     * @param to 제외할 종료 시각
     * @param page 0 기반 페이지
     * @param size 페이지 크기
     * @return 체결 정보와 전체 건수
     */
    @Transactional(readOnly = true)
    public AdminTradeResponse.Trades getAdminTrades(
            Long playerId, Long memberId, Instant from, Instant to, int page, int size) {
        /*
            1단계: 페이지·시각 범위를 검증하고 DB에서 필터링과 정렬을 끝낸다
         */
        if (page < 0 || size < 1 || size > 100 || (from != null && to != null && !from.isBefore(to))) {
            throw new IllegalArgumentException("invalid page, size or time range");
        }

        PageRequest pageRequest = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        Page<Trade> tradePage = tradeRepository.findAdminTrades(playerId, memberId, from, to, pageRequest);

        /*
            2단계: ORM 값을 현재 스레드에서 읽은 뒤 불변 응답으로 만든다
         */
        List<AdminTradeResponse.Trade> content = tradePage.getContent().stream()
                .map(trade -> new AdminTradeResponse.Trade(
                        trade.getId(),
                        trade.getPlayerId(),
                        trade.getBuyOrderId(),
                        trade.getSellOrderId(),
                        trade.getBuyerId(),
                        trade.getSellerId(),
                        trade.getPrice(),
                        trade.getQuantity(),
                        trade.getExecutedAt()))
                .toList();

        return new AdminTradeResponse.Trades(content, page, size, tradePage.getTotalElements(), tradePage.getTotalPages());
    }

    /** UTC 오늘의 선수별 체결 수량을 조회한다. */
    @Transactional(readOnly = true)
    public Map<Long, Long> getTodayVolumes(List<Long> playerIdList) {
        if (playerIdList.isEmpty()) {
            return Map.of();
        }

        Instant from = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC)
                .atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = from.plusSeconds(86_400);
        return tradeRepository.findVolumeByPlayerIdInAndExecutedAtBetween(playerIdList, from, to)
                .stream()
                .collect(Collectors.toMap(
                        TradeRepository.PlayerVolume::getPlayerId,
                        TradeRepository.PlayerVolume::getVolume));
    }

    /**
     * 현재 주문에 적용할 수수료율을 조회한다.
     *
     * @return 현재 수수료율(bp). {@code 25 = 0.25%}
     */
    @Transactional(readOnly = true)
    public int getFeeRateBp() {
        return marketConfigService.getFeeRateBp();
    }

    /**
     * 선수 한 명의 상위 N호가 스냅샷을 조회한다 (§9.1).
     * <p>
     * 리포지토리는 활성 주문을 매수·매도와 가격별로 묶고 같은 가격의 잔량을 합산한 뒤,
     * 양쪽에서 각각 상위 N개 가격을 조회한다. 이 서비스는 합쳐서 받은 결과를 주문 방향으로
     * 나누고 각 가격과 합산 잔량을 {@link OrderbookResponse.Level}로 변환한다.
     * <p>
     * 정렬은 체결 우선순위를 따른다. 매수 호가는 높은 가격부터, 매도 호가는 낮은 가격부터
     * 반환하며 한쪽에 호가가 없으면 해당 목록은 빈 목록이다.
     *
     * @param playerId 조회할 선수 ID
     * @param N        매수·매도에서 각각 조회할 최대 가격 단계 수
     * @return 체결 우선순서로 정렬된 매수·매도 호가 목록
     */
    @Transactional(readOnly = true)
    public OrderbookResponse getOrderBook(long playerId, long N) {
        List<OrderBookLevel> orderBookLevelList = orderRepository.findTopNByPlayerId(playerId, N);

        List<OrderbookResponse.Level> bidList = orderBookLevelList.stream()
                .filter(level -> level.getSide().equals(OrderSide.BUY.name()))
                .map(level -> new OrderbookResponse.Level(level.getPrice(), level.getQuantity()))
                .toList();
        List<OrderbookResponse.Level> asksList = orderBookLevelList.stream()
                .filter(level -> level.getSide().equals(OrderSide.SELL.name()))
                .map(level -> new OrderbookResponse.Level(level.getPrice(), level.getQuantity()))
                .toList();

        return new OrderbookResponse(bidList, asksList);
    }

    /**
     * 선수 한 명의 최근 체결 이력을 조회한다.
     * <p>
     * {@link TradeRepository}가 체결 ID 내림차순으로 조회한 최대 50건의 순서를 유지하면서,
     * 각 체결의 가격·수량·체결 시각만 {@link TradeResponse}로 변환한다. 체결 이력이 없으면
     * {@code null} 대신 빈 목록을 반환한다.
     *
     * @param playerId 조회할 선수 ID
     * @return 최신 체결부터 정렬된 최대 50건의 체결 목록
     */
    @Transactional(readOnly = true)
    public List<TradeResponse> getRecentTrades(long playerId) {
        return tradeRepository.findTop50ByPlayerIdOrderByIdDesc(playerId).stream()
                .map(trade -> new TradeResponse(
                        trade.getPrice(),
                        trade.getQuantity(),
                        trade.getExecutedAt()
                    )
                ).toList();
    }

}
