package com.dfkef.footballstock.market.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.market.service.LiveCandleAggregator;
import com.dfkef.footballstock.market.service.LiveCandleSnapshot;
import com.dfkef.footballstock.market.service.MatchingEngine;
import com.dfkef.footballstock.market.service.TradeSettler;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import java.lang.reflect.Constructor;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** 체결 이벤트가 커밋된 뒤에만 실시간 봉 메모리에 반영되는 연결 계약을 검증한다. */
class TradeEventAfterCommitIntegrationTest {

    private static final long PLAYER_ID = 1L;
    private static final Instant EXECUTED_AT = Instant.parse("2026-07-22T10:05:30Z");
    private static final String LISTENER_CLASS_NAME =
            "com.dfkef.footballstock.market.service.AfterCommitTradeEventListener";

    private AnnotationConfigApplicationContext context;
    private LiveCandleAggregator liveCandleAggregator;
    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() throws ClassNotFoundException {
        context = new AnnotationConfigApplicationContext();
        context.register(TestTransactionConfig.class);
        context.registerBean(Class.forName(LISTENER_CLASS_NAME));
        context.refresh();

        liveCandleAggregator = context.getBean(LiveCandleAggregator.class);
        transactionTemplate = new TransactionTemplate(
                context.getBean(PlatformTransactionManager.class));
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    @DisplayName("체결 이벤트는 트랜잭션 안에서 소비되지 않고 커밋 성공 뒤 메모리 봉에 반영된다")
    void appliesTradeToLiveCandleOnlyAfterCommit() throws ReflectiveOperationException {
        MatchScenario scenario = matchScenario();

        transactionTemplate.executeWithoutResult(status -> {
            scenario.engine().match(scenario.incoming());

            assertTrue(liveCandleAggregator.getSnapshots(PLAYER_ID).isEmpty());
        });

        LiveCandleSnapshot snapshot = liveCandleAggregator.getSnapshots(PLAYER_ID).getFirst();
        assertEquals(Instant.parse("2026-07-22T10:05:00Z"), snapshot.bucketStart());
        assertEquals(5_000L, snapshot.openPrice());
        assertEquals(5_000L, snapshot.closePrice());
        assertEquals(2L, snapshot.volume());
        assertEquals(1L, snapshot.version());
    }

    @Test
    @DisplayName("체결 트랜잭션이 롤백되면 발행된 이벤트를 메모리 봉에 반영하지 않는다")
    void ignoresTradeEventAfterRollback() throws ReflectiveOperationException {
        MatchScenario scenario = matchScenario();

        transactionTemplate.executeWithoutResult(status -> {
            scenario.engine().match(scenario.incoming());
            status.setRollbackOnly();
        });

        assertTrue(liveCandleAggregator.getSnapshots(PLAYER_ID).isEmpty());
    }

    private MatchScenario matchScenario() throws ReflectiveOperationException {
        OrderRepository orderRepository = mock(OrderRepository.class);
        TradeRepository tradeRepository = mock(TradeRepository.class);
        TradeSettler tradeSettler = mock(TradeSettler.class);
        MatchingEngine engine = createEngine(orderRepository, tradeRepository, tradeSettler);

        Order incoming = order(10L, 100L, OrderSide.BUY, 5_030L);
        Order bestSell = order(20L, 200L, OrderSide.SELL, 5_000L);
        when(incoming.getRemainingQuantity()).thenReturn(2L, 2L, 0L);
        when(bestSell.getRemainingQuantity()).thenReturn(2L);
        when(orderRepository.findBestCounterOrderForUpdate(
                PLAYER_ID,
                OrderSide.SELL.name(),
                5_030L)).thenReturn(Optional.of(bestSell));
        when(tradeRepository.save(any(Trade.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        return new MatchScenario(engine, incoming);
    }

    private MatchingEngine createEngine(
            OrderRepository orderRepository,
            TradeRepository tradeRepository,
            TradeSettler tradeSettler
    ) throws ReflectiveOperationException {
        Constructor<?> constructor = Arrays.stream(MatchingEngine.class.getDeclaredConstructors())
                .filter(candidate -> Arrays.asList(candidate.getParameterTypes())
                        .contains(ApplicationEventPublisher.class))
                .findFirst()
                .orElseThrow(() -> new NoSuchMethodException(
                        "MatchingEngine에 ApplicationEventPublisher 의존성이 필요합니다."));

        Object[] arguments = Arrays.stream(constructor.getParameterTypes())
                .map(parameterType -> dependency(
                        parameterType,
                        orderRepository,
                        tradeRepository,
                        tradeSettler))
                .toArray();
        return (MatchingEngine) constructor.newInstance(arguments);
    }

    private Object dependency(
            Class<?> parameterType,
            OrderRepository orderRepository,
            TradeRepository tradeRepository,
            TradeSettler tradeSettler
    ) {
        if (parameterType == OrderRepository.class) {
            return orderRepository;
        }
        if (parameterType == TradeRepository.class) {
            return tradeRepository;
        }
        if (parameterType == TradeSettler.class) {
            return tradeSettler;
        }
        if (parameterType == Clock.class) {
            return Clock.fixed(EXECUTED_AT, ZoneOffset.UTC);
        }
        if (parameterType == ApplicationEventPublisher.class) {
            return context;
        }
        throw new IllegalArgumentException("지원하지 않는 생성자 인수입니다: " + parameterType.getName());
    }

    private Order order(long orderId, long memberId, OrderSide side, long price) {
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(PLAYER_ID);
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(memberId);

        Order order = mock(Order.class);
        when(order.getId()).thenReturn(orderId);
        when(order.getPlayer()).thenReturn(player);
        when(order.getMember()).thenReturn(member);
        when(order.getSide()).thenReturn(side);
        when(order.getPrice()).thenReturn(price);
        return order;
    }

    private record MatchScenario(MatchingEngine engine, Order incoming) {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class TestTransactionConfig {

        @Bean
        LiveCandleAggregator liveCandleAggregator() {
            return new LiveCandleAggregator();
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return new TestTransactionManager();
        }
    }

    /** DB 없이 Spring의 커밋·롤백 동기화 콜백만 실행하는 테스트용 트랜잭션 관리자다. */
    static class TestTransactionManager extends AbstractPlatformTransactionManager {

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
