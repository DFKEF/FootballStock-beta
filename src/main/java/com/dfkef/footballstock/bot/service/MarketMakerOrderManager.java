package com.dfkef.footballstock.bot.service;

import com.dfkef.footballstock.bot.domain.MarketMakerOrderBlockReason;
import com.dfkef.footballstock.bot.domain.MarketMakerState;
import com.dfkef.footballstock.bot.repository.MarketMakerStateRepository;
import com.dfkef.footballstock.bot.strategy.MarketMakerOrderPlanCalculator;
import com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.PriceLevel;
import com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.OrderUpdatePlan;
import com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.OrderPlanInput;
import com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.ExistingOrder;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.service.OrderExecutor;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.market.service.OrderValidator.PriceBand;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import com.dfkef.footballstock.market.domain.OrderEventPolicy;
import com.dfkef.footballstock.market.dto.OrderResponse;

/**
 * 수량 기반 MM 호가 정합화 — 최신 N·자산으로 유지/취소/국고 이관/일반 주문 제출을 맞춘다.
 * <p>
 * <b>왜 있나</b> — MM 호가는 틱마다 전부 지우고 다시 내지 않는다. 가격·수량이 그대로인 주문은 시간 우선권을 지키고,
 * 외부 주문·취소·체결로 N이나 자산이 바뀐 만큼만 고쳐야 한다. 그 "지금 있어야 할 호가와 실제 호가의 차이 맞추기"를 한곳에서 한다.
 * <p>
 * 외부 명령과 같은 트랜잭션·같은 선수 락 안에서 호출된다. 이 클래스는 트랜잭션을 열지 않는다.
 * MM 주문도 {@link OrderService}로 내므로 일반 지정가·가격시간우선·수수료·자기 체결 금지 규칙을 그대로 탄다.
 * post-only를 쓰지 않아, 체결할 상대가 있으면 MM 주문을 버리지 않고 일반 매칭으로 체결한다.
 * <p>
 * <b>흐름</b> — 한 바퀴마다:
 * <ol>
 *   <li>최신 N·MM 현금/주식·국고·접수 밴드·기존 MM 주문을 읽어 계획을 세운다({@link MarketMakerOrderPlanCalculator#plan}).</li>
 *   <li>계획에 없는 MM 주문을 정상 취소한다(자기 반대 주문과 교차하지 않도록 먼저).</li>
 *   <li>새 매도에 모자란 주식만 국고에서 정식 이관한다. 이관은 N을 바꾸지 않는다.</li>
 *   <li>가까운 가격부터 새 주문을 낸다. 체결이 일어나면 N이 바뀌었으므로 남은 옛 계획을 버리고 다음 바퀴로 간다.</li>
 * </ol>
 * 체결이 없는 바퀴에서 끝난다. 체결은 외부 대기 잔량을 줄이므로 매 바퀴가 진행이다. 정해진 바퀴 안에 끝나지 않으면
 * 예외로 명령 전체를 되돌린다 — 빈 호가로 조용히 성공 처리하지 않는다.
 * <p>
 * <b>호출하는 곳</b> — {@code BotOrderService}(외부 명령 전·후), {@code ValueTradingCycleService}(회차 판단 전·후).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MarketMakerOrderManager {

    /** 정합화 바퀴 상한. 매 바퀴 외부 대기 주문과 체결해야 다음 바퀴로 가므로 정상 흐름에서는 닿지 않는다. */
    private static final int MAX_ROUNDS = 1_000;

    /** 호가창에 걸려 있는 주문 상태 — 신규와 부분 체결. */
    private static final List<OrderStatus> ACTIVE_STATUS_LIST = List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED);

    private final MarketMakerStateRepository marketMakerStateRepository;
    private final OrderRepository orderRepository;
    private final WalletRepository walletRepository;
    private final HoldingRepository holdingRepository;
    private final MemberRepository memberRepository;
    private final AccountTransactionService accountTransactionService;
    private final OrderExecutor orderExecutor;
    // OrderService는 봇 쪽을 직접 부르지 않고 이벤트로만 알리므로, 바로 주입해도 서로를 부르는 고리가 생기지 않는다.
    private final OrderService orderService;
    private final MarketMakerOrderPlanCalculator marketMakerOrderPlanCalculator;
    private final Clock clock;

    /**
     * 종목에 수량 기반 MM 상태가 있으면 그 MM 회원 ID를 돌려준다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotOrderService.cancelActiveBotOrders}(강도 변경 때 MM 지속 호가 제외).
     *
     * @param playerId 종목 ID
     * @return 새 MM 회원 ID, 없으면 빈 값
     */
    public Optional<Long> findMarketMakerId(long playerId) {
        return marketMakerStateRepository.findById(playerId).map(MarketMakerState::getMarketMakerId);
    }

    /**
     * 선수 락을 잡은 호출부에서 MM 호가를 최신 상태로 맞춘다. 새 MM 상태가 없는 종목은 아무것도 하지 않는다.
     * <p>
     * 거래 중단 종목은 새 주문을 받을 수 없어 그대로 둔다. 봇 강도가 OFF면
     * MM 주문을 정상 취소하고 상태는 보존한다.
     * <p>
     * <b>호출하는 곳</b>: 모두 {@code MarketMakerStrategy.manageOrders}를 거쳐 온다.
     * <ul>
     *   <li>{@code BotOrderService}: 사용자 주문 전·후와 취소 후의 이벤트, 고정 의도 접수 전·후, 정리·강도 변경 후,
     *       {@code manageMarketMakerOrders}</li>
     *   <li>{@code ValueTradingCycleService}: 회차 판단 전·후, 은퇴 후</li>
     * </ul>
     *
     * @param player 락을 잡은 종목
     */
    public void manageOrders(Player player) {
        // 새 MM 상태가 없거나 거래 중단 종목이면 그대로 둔다.
        MarketMakerState state = marketMakerStateRepository.findById(player.getId()).orElse(null);
        if (state == null || player.getStatus() != PlayerStatus.LISTED) {
            return;
        }

        long marketMakerId = state.getMarketMakerId();

        // 설정 OFF·봇 OFF는 MM 정지다. 새 주문 없이 기존 MM 주문만 정상 경로로 해제한다.
        if (player.getBotIntensity() == BotIntensity.OFF) {
            activeOrderList(marketMakerId, player.getId())
                    .forEach(order -> orderService.cancelOrder(marketMakerId, order.getId(), OrderEventPolicy.SUPPRESS));

            state.recordOrderBlockReasons(
                    MarketMakerOrderBlockReason.DISABLED, MarketMakerOrderBlockReason.DISABLED, clock.instant());
            log.debug("MM ladder disabled. playerId={}, marketMakerId={}", player.getId(), marketMakerId);
            return;
        }

        for (int round = 1; round <= MAX_ROUNDS; round++) {
            /*
                1단계: 최신 N·자산·밴드·기존 주문으로 계획을 세운다
             */
            List<Order> activeOrderList = activeOrderList(marketMakerId, player.getId());
            OrderUpdatePlan plan = marketMakerOrderPlanCalculator.plan(snapshot(player, state, activeOrderList));

            /*
                2단계: 계획에 없는 MM 주문을 먼저 정상 취소해 자산을 풀고 자기 교차를 막는다
             */
            // 계획은 주문 ID만 돌려주므로, 이번 바퀴에 잠가 읽은 주문을 ID로 찾는 표를 만든다.
            Map<Long, Order> activeOrderMap = activeOrderList.stream()
                    .collect(Collectors.toMap(Order::getId, Function.identity()));

            plan.cancelOrderIdList().forEach(orderId ->
                    orderService.cancelOrder(marketMakerId, activeOrderMap.get(orderId).getId(), OrderEventPolicy.SUPPRESS));

            /*
                3단계: 새 매도에 모자란 주식만 국고에서 정식 이관한다. N은 그대로다
             */
            // 이번 바퀴에 새로 낼 매도 수량 합계. 유지하는 기존 매도는 이미 예약돼 있어 포함하지 않는다.
            long newSellQuantity = plan.newSellList().stream().mapToLong(PriceLevel::quantity).sum();
            if (newSellQuantity > 0L) {
                replenishFromTreasury(player, marketMakerId, newSellQuantity);
            }

            /*
                4단계: 가까운 가격부터 일반 주문으로 낸다. 체결이 나면 N이 바뀌었으므로 남은 계획을 버린다
             */
            // 매도에서 체결이 나면 ||가 매수 제출을 건너뛴다 — 바뀐 N으로 다음 바퀴에서 다시 계획한다.
            boolean traded = submitLevels(player, marketMakerId, OrderSide.SELL, plan.newSellList())
                    || submitLevels(player, marketMakerId, OrderSide.BUY, plan.newBuyList());

            // 체결 없이 계획을 다 냈으면 공백 원인을 남기고 끝낸다.
            if (!traded) {
                state.recordOrderBlockReasons(plan.sellReason(), plan.buyReason(), clock.instant());
                log.debug("MM orders updated. playerId={}, netSold={}, round={}, kept={}, cancelled={}, "
                                + "newSell={}, newBuy={}, sellReason={}, buyReason={}",
                        player.getId(), state.getNetSoldQuantity(), round, plan.keepOrderIdList().size(),
                        plan.cancelOrderIdList().size(), plan.newSellList(), plan.newBuyList(),
                        plan.sellReason(), plan.buyReason());
                return;
            }
        }

        // 정해진 바퀴 안에 체결 없이 끝나지 못하면 실패로 드러낸다.
        log.warn("MM order update failed. playerId={}, netSold={}, reason={}",
                player.getId(), state.getNetSoldQuantity(), MarketMakerOrderBlockReason.ORDER_UPDATE_FAILED);
        throw new IllegalStateException("MM order update exceeded round limit. playerId=" + player.getId());
    }

    /** 계획에 넘길 MM 상태·자산·밴드·기존 주문을 모은다. 지갑·보유 행은 락을 잡아 읽는다. 호출: {@link #manageOrders}. */
    private OrderPlanInput snapshot(Player player, MarketMakerState state, List<Order> activeOrderList) {
        long marketMakerId = state.getMarketMakerId();

        /*
            1단계: MM 지갑·보유를 잠가 읽고, 국고 잔량과 외부 주식 수를 구한다.
                  MM 보유 = 가용 + 매도 예약. 걸려 있는 매도 주문의 주식도 MM 것이다
         */
        Wallet wallet = walletRepository.findWithLockByMemberId(marketMakerId)
                .orElseThrow(() -> new IllegalStateException("wallet not found. memberId=" + marketMakerId));

        long ownQuantity = holdingRepository.findWithLockByMemberIdAndPlayerId(marketMakerId, player.getId())
                .map(holding -> Math.addExact(holding.getQuantity(), holding.getLockedQuantity()))
                .orElse(0L);

        long treasuryShares = accountTransactionService.getTreasuryShares(player.getId());

        // 외부 주식 = 총발행량 − 국고 − MM 보유. MM이 사들일 수 있는 최대 수량이다.
        long externalQuantity = Math.subtractExact(
                Math.subtractExact(player.getTotalShares(), treasuryShares), ownQuantity);

        /*
            2단계: 실제 접수와 같은 가격 밴드와 현재 수수료율을 읽는다
         */
        PriceBand priceBand = orderExecutor.priceBand(player);
        int feeRateBp = orderExecutor.currentFeeRateBp();

        /*
            3단계: 기존 주문을 계획 입력으로 옮긴다. 매수는 남은 예약금을 함께 넘겨 현금 한도에 넣고,
                  수수료율이 바뀐 뒤의 옛 주문은 유지 대상에서 빠지도록 표시한다
         */
        List<ExistingOrder> restingQuoteList = activeOrderList.stream()
                .map(order -> new ExistingOrder(
                        order.getId(),
                        order.getSide(),
                        order.getPrice(),
                        order.getRemainingQuantity(),
                        order.getSide() == OrderSide.BUY ? orderExecutor.remainingBuyReservationUnit(order) : 0L,
                        order.getFeeRateSnapshotBp() == feeRateBp))
                .toList();

        /*
            4단계: 계획 입력으로 묶는다
         */
        return new OrderPlanInput(
                state.priceScheduleSettings(),
                state.getNetSoldQuantity(),
                priceBand.lowerPt(),
                priceBand.upperPt(),
                feeRateBp,
                // 현금 한도는 가용 + 예약 전체다. 유지할 매수의 예약금은 계획이 이 한도에서 먼저 뺀다.
                Math.addExact(wallet.getBalance(), wallet.getLockedBalance()),
                // 팔 수 있는 주식 = MM 보유 + 국고 잔량. 모자란 만큼은 3단계에서 국고가 채운다.
                Math.addExact(ownQuantity, treasuryShares),
                externalQuantity,
                restingQuoteList);
    }

    /** MM 보유 가용 수량이 새 매도 합계보다 적으면 그 차이만 국고에서 이관한다. 호출: {@link #manageOrders}. */
    private void replenishFromTreasury(Player player, long marketMakerId, long newSellQuantity) {
        Holding holding = holdingRepository.findWithLockByMemberIdAndPlayerId(marketMakerId, player.getId())
                .orElseGet(() -> holdingRepository.save(Holding.createEmpty(marketMakerId, player.getId())));

        // 새 매도는 가용 수량에서만 예약되므로, 가용 수량과 비교해 모자란 만큼만 옮긴다.
        long shortfall = newSellQuantity - holding.getQuantity();
        if (shortfall <= 0L) {
            return;
        }

        // 국고에서 MM으로 옮긴 기록을 남긴다.
        accountTransactionService.recordTreasuryTransfer(
                player, memberRepository.getReferenceById(marketMakerId), shortfall);

        // 산 것이 아니라 이관이라 매입 원가는 0으로 더한다.
        holding.addBought(shortfall, 0L);

        log.debug("MM treasury replenished. playerId={}, marketMakerId={}, quantity={}",
                player.getId(), marketMakerId, shortfall);
    }

    /**
     * 가까운 단계부터 공유 코어로 주문을 낸다. 한 주문이라도 체결되면 즉시 멈추고 참을 돌려준다.
     * 호출: {@link #manageOrders}.
     */
    private boolean submitLevels(Player player, long marketMakerId, OrderSide side, List<PriceLevel> levelList) {
        for (PriceLevel level : levelList) {
            // MM 자신의 주문은 알림을 끈다(SUPPRESS). 알리면 이 갱신이 이벤트를 거쳐 다시 자기 자신을 부른다.
            OrderResponse order = orderService.placeOrder(marketMakerId,
                    new OrderRequest(player.getId(), side, level.pricePt(), level.quantity()),
                    OrderEventPolicy.SUPPRESS, savedOrder -> {}, null);

            // 남은 수량이 주문 수량보다 적으면 접수 즉시 일부라도 체결됐다는 뜻이다.
            if (order.remainingQuantity() < order.quantity()) {
                return true;
            }
        }

        return false;
    }

    /** MM의 이 종목 활성 주문을 우선순위(생성 시각·ID) 순으로 잠가 읽는다. 호출: {@link #manageOrders}(OFF 취소, 매 바퀴 계획). */
    private List<Order> activeOrderList(long marketMakerId, long playerId) {
        return orderRepository.findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(
                marketMakerId, playerId, ACTIVE_STATUS_LIST);
    }
}
