package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.bot.domain.BotStrategyType;

import com.dfkef.footballstock.bot.domain.BotObservationType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.strategy.BotExpectationCalculator;
import com.dfkef.footballstock.bot.strategy.PanicStrategy;
import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.feed.service.FixtureRosterService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.AssetSnapshot;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotVisibleEvent;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.EventSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.PlayerAlphaKey;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.RatingKey;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.RatingSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.TickSnapshot;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** {@link BotContextFactory}의 전략 입력 스냅샷 조립을 검증한다. */
class BotContextFactoryTest {

    private static final long BOT_ID = 44L;
    private static final long OTHER_BOT_ID = 45L;
    private static final long PLAYER_ID = 7L;
    private static final long EXTERNAL_PLAYER_ID = 276L;
    private static final long LISTING_PRICE_PT = 10_000L;
    private static final Instant STARTED_AT = Instant.parse("2026-08-10T00:00:00Z");

    private final PlayerMatchEventRepository eventRepository = mock(PlayerMatchEventRepository.class);
    private final DividendPayoutRepository dividendPayoutRepository = mock(DividendPayoutRepository.class);
    private final TradeRepository tradeRepository = mock(TradeRepository.class);
    private final HoldingRepository holdingRepository = mock(HoldingRepository.class);
    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final MarketConfigService marketConfigService = mock(MarketConfigService.class);
    private final Clock clock = mock(Clock.class);
    private BotContextFactory factory;
    private BotInputLifecycle lifecycle;

    @Test
    void anUnobservedSupersededOriginalCannotStarveTheNextFixturesInput() {
        BotConfig bot = botConfig(null);
        when(bot.getStrategy()).thenReturn(BotStrategyType.PANIC);
        Player player = bot.getPlayer();
        List<PlayerMatchEvent> events = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            Fixture fixture = mock(Fixture.class);
            when(fixture.getId()).thenReturn(index == 2 ? 32L : 31L);
            PlayerMatchEvent event = mock(PlayerMatchEvent.class);
            when(event.getId()).thenReturn(101L + index);
            when(event.getFixture()).thenReturn(fixture);
            when(event.getPlayer()).thenReturn(player);
            when(event.getEventType()).thenReturn(index == 1 ? EventType.VAR_CANCEL : EventType.GOAL);
            when(event.getExternalPlayerId()).thenReturn(EXTERNAL_PLAYER_ID);
            when(event.getExternalTeamId()).thenReturn(50L);
            when(event.getReceivedAt()).thenReturn(STARTED_AT.plusSeconds(index));
            if (index == 1) when(event.getSupersedesEvent()).thenReturn(events.getFirst());
            events.add(event);
        }
        when(eventRepository.findAll()).thenReturn(events);
        when(observationRepository.findByBotId(BOT_ID)).thenReturn(List.of(
                new com.dfkef.footballstock.bot.domain.BotInputObservation(BOT_ID,
                        new com.dfkef.footballstock.bot.dto.BotDecisionData.Observation(BotObservationType.EVENT, "102", 31L, STARTED_AT), STARTED_AT)));
        stubWallet();
        when(clock.instant()).thenReturn(STARTED_AT.plusSeconds(300));

        BotContext context = factory.createForOrderDecision(bot, factory.loadTickSnapshot(List.of(bot), clock.instant()), true);

        assertEquals(32L, context.panicInput().fixtureId());
        assertEquals(List.of(103L), context.visibleEvents().stream().map(BotVisibleEvent::eventId).toList());
    }

    @Test
    void terminalCorrectionStillIdentifiesTheOriginalOrderBasisAcrossMultipleCorrections() {
        BotConfig bot = botConfig(null);
        when(bot.getStrategy()).thenReturn(BotStrategyType.PANIC);
        Fixture fixture = mock(Fixture.class);
        when(fixture.getId()).thenReturn(31L);
        Player player = bot.getPlayer();
        List<PlayerMatchEvent> events = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            PlayerMatchEvent event = mock(PlayerMatchEvent.class);
            when(event.getId()).thenReturn(101L + index);
            when(event.getFixture()).thenReturn(fixture);
            when(event.getPlayer()).thenReturn(player);
            when(event.getEventType()).thenReturn(index == 2 ? EventType.VAR_CANCEL : EventType.GOAL);
            when(event.getExternalPlayerId()).thenReturn(EXTERNAL_PLAYER_ID);
            when(event.getExternalTeamId()).thenReturn(50L);
            when(event.getMinute()).thenReturn(20);
            when(event.getProvider()).thenReturn("API_FOOTBALL");
            when(event.getReceivedAt()).thenReturn(STARTED_AT.plusSeconds(index));
            if (index > 0) when(event.getSupersedesEvent()).thenReturn(events.getLast());
            events.add(event);
        }
        when(eventRepository.findAll()).thenReturn(events);
        stubWallet();
        when(clock.instant()).thenReturn(STARTED_AT.plusSeconds(300));

        var input = factory.createForOrderDecision(bot, factory.loadTickSnapshot(List.of(bot), clock.instant()), true).panicInput();

        assertEquals(List.of(103L), input.activeEvents().stream()
                .filter(event -> java.util.Objects.equals(event.supersedesEventId(), 101L))
                .map(com.dfkef.footballstock.bot.dto.PanicData.EventBasis::eventId).toList());
    }
    private final com.dfkef.footballstock.bot.repository.PanicBotStateRepository panicStateRepository =
            mock(com.dfkef.footballstock.bot.repository.PanicBotStateRepository.class);
    private final com.dfkef.footballstock.bot.repository.BotInputObservationRepository observationRepository =
            mock(com.dfkef.footballstock.bot.repository.BotInputObservationRepository.class);

    @Test
    void delayedOldFixtureEventsUseThatFixturesHistoricalTeamInsteadOfTheNewRatingTeam() {
        BotConfig bot = botConfig(null);
        when(bot.getStrategy()).thenReturn(BotStrategyType.PANIC);
        var oldState = new com.dfkef.footballstock.bot.domain.PanicBotState(BOT_ID, PLAYER_ID, 31L);
        oldState.record(new com.dfkef.footballstock.bot.dto.PanicData.State(31L, true, 6_000, 6_000, 6_000, 50L), STARTED_AT);
        var newState = new com.dfkef.footballstock.bot.domain.PanicBotState(BOT_ID, PLAYER_ID, 32L);
        newState.record(new com.dfkef.footballstock.bot.dto.PanicData.State(32L, true, 8_000, 8_000, 8_000, 70L), STARTED_AT.plusSeconds(1));
        when(panicStateRepository.findByBotIdOrderByUpdatedAtAsc(BOT_ID)).thenReturn(List.of(oldState, newState));
        var snapshot = snapshot(STARTED_AT.plusSeconds(300), List.of(
                event(1L, 31L, PLAYER_ID, EventType.GOAL, EXTERNAL_PLAYER_ID, 50L, STARTED_AT),
                event(2L, 31L, null, EventType.GOAL, 999L, 50L, STARTED_AT)),
                Map.of(new RatingKey(32L, EXTERNAL_PLAYER_ID, "f2"), new RatingSnapshot(70L, 8_000, STARTED_AT)));

        BotContext first = factory.createForOrderDecision(bot, snapshot, true);
        assertEquals(List.of(), first.visibleEvents());
        when(observationRepository.findByBotId(BOT_ID)).thenReturn(List.of(
                new com.dfkef.footballstock.bot.domain.BotInputObservation(BOT_ID,
                        new com.dfkef.footballstock.bot.dto.BotDecisionData.Observation(BotObservationType.RATING, "32:276:f2", 32L, STARTED_AT), STARTED_AT)));
        BotContext second = factory.createForOrderDecision(bot, snapshot, true);

        assertEquals(50L, second.externalTeamId());
        assertEquals(31L, second.panicInput().fixtureId());
        assertEquals(OrderSide.BUY, new PanicStrategy().evaluate(second).newOrders().getFirst().side());
    }

    @Test
    void elapsedRetentionDoesNotDeleteAnUnobservedFinalRating() {
        BotConfig bot = botConfig(null);
        when(bot.getStrategy()).thenReturn(BotStrategyType.PANIC);
        when(bot.getParams()).thenReturn("{\"latencySec\":600}");
        stubWallet();
        lifecycle.updateRating(31L, EXTERNAL_PLAYER_ID, 50L, 8_000, "final-unseen", STARTED_AT);
        lifecycle.markFixtureClosing(31L, STARTED_AT);
        when(clock.instant()).thenReturn(STARTED_AT.plusSeconds(360));

        lifecycle.clearExpiredClosingFixtures(clock.instant(), List.of(bot));
        TickSnapshot snapshot = factory.loadTickSnapshot(List.of(bot), clock.instant());

        assertEquals(1, snapshot.ratingMap().size());
    }
    private final com.dfkef.footballstock.market.repository.PriceCandleRepository candleRepository =
            mock(com.dfkef.footballstock.market.repository.PriceCandleRepository.class);

    @Test
    void momentumUsesOnlyClosedActualCandlesInItsConfiguredUtcWindow() {
        BotConfig bot = botConfig(null);
        when(bot.getStrategy()).thenReturn(BotStrategyType.MOMENTUM);
        when(bot.getParams()).thenReturn("{\"latencySec\":0,\"horizon\":\"SHORT\"}");
        stubWallet();
        Instant now = STARTED_AT.plusSeconds(17 * 60 + 30);
        when(clock.instant()).thenReturn(now);
        var closed = mock(com.dfkef.footballstock.market.domain.PriceCandle.class);
        var ongoing = mock(com.dfkef.footballstock.market.domain.PriceCandle.class);
        when(closed.getBucketStart()).thenReturn(STARTED_AT.plusSeconds(16 * 60));
        when(closed.getClosePrice()).thenReturn(10_123L);
        when(ongoing.getBucketStart()).thenReturn(STARTED_AT.plusSeconds(17 * 60));
        when(candleRepository.findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
                PLAYER_ID, com.dfkef.footballstock.market.domain.CandleInterval.MIN_1,
                STARTED_AT.plusSeconds(2 * 60), STARTED_AT.plusSeconds(17 * 60)))
                .thenReturn(List.of(closed, ongoing));

        var input = factory.createForOrderDecision(bot, factory.loadTickSnapshot(List.of(bot), clock.instant()), true).momentumInput();

        assertEquals(STARTED_AT.plusSeconds(2 * 60), input.windowStart());
        assertEquals(STARTED_AT.plusSeconds(17 * 60), input.windowEnd());
        assertEquals(List.of(new com.dfkef.footballstock.bot.dto.MomentumData.Candle(
                STARTED_AT.plusSeconds(16 * 60), 10_123L)), input.candles());
        assertNull(input.latestTrade());
    }

    @Test
    void uncommittedRatingRemainsVisibleForRetry() {
        BotConfig bot = botConfig(null);
        when(bot.getStrategy()).thenReturn(BotStrategyType.PANIC);
        stubWallet();
        lifecycle.updateRating(31L, EXTERNAL_PLAYER_ID, 50L, 8_000, "rating-retry", STARTED_AT);
        when(clock.instant()).thenReturn(STARTED_AT.plusSeconds(120));
        TickSnapshot snapshot = factory.loadTickSnapshot(List.of(bot), clock.instant());

        BotContext first = factory.createForOrderDecision(bot, snapshot, true);
        BotContext retry = factory.createForOrderDecision(bot, snapshot, true);

        assertEquals(8_000, first.ratingMilli());
        assertEquals(8_000, retry.ratingMilli());
        assertEquals("rating-retry", retry.panicInput().ratingSnapshotId());
    }

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(STARTED_AT);
        lifecycle = new BotInputLifecycle(observationRepository, clock);
        factory = new BotContextFactory(
                eventRepository,
                dividendPayoutRepository,
                tradeRepository,
                holdingRepository,
                walletRepository,
                marketConfigService,
                new BotExpectationCalculator(),
                new ObjectMapper(),
                lifecycle,
                mock(com.dfkef.footballstock.bot.repository.BotOrderSignalRepository.class),
                mock(com.dfkef.footballstock.bot.repository.MomentumBotStateRepository.class),
                panicStateRepository,
                observationRepository,
                mock(com.dfkef.footballstock.market.repository.OrderRepository.class),
                candleRepository);
        lifecycle.initialize();
    }

    @ParameterizedTest
    @EnumSource(BotStrategyType.class)
    @DisplayName("모멘텀·패닉의 가용분을 구분하고 MM·Value와 은퇴 판단의 총자산은 유지한다")
    void separatesAvailableAssetsWithoutChangingManagedStrategies(BotStrategyType strategy) {
        BotConfig botConfig = botConfig(null);
        when(botConfig.getStrategy()).thenReturn(strategy);
        if (strategy == BotStrategyType.VALUE) {
            when(botConfig.getParams()).thenReturn("""
                    {"latencySec":0,"alpha":0.10,
                     "newsFactorMilli":{"INJURY":900,"SUSPENSION":950,"RETURN":1050}}
                    """);
            when(botConfig.getPlayer().getEs0BaselineMilli()).thenReturn(1_000L);
        }
        Wallet wallet = mock(Wallet.class);
        Holding holding = mock(Holding.class);

        when(walletRepository.findAllById(List.of(BOT_ID))).thenReturn(List.of(wallet));
        when(wallet.getMemberId()).thenReturn(BOT_ID);
        when(wallet.getBalance()).thenReturn(400_000_000L);
        when(wallet.getLockedBalance()).thenReturn(8_000_000L);
        when(holdingRepository.findByMemberIdInAndPlayerIdIn(
                List.of(BOT_ID), List.of(PLAYER_ID)))
                .thenReturn(List.of(holding));
        when(holding.getMemberId()).thenReturn(BOT_ID);
        when(holding.getPlayerId()).thenReturn(PLAYER_ID);
        when(holding.getQuantity()).thenReturn(30L);
        when(holding.getLockedQuantity()).thenReturn(10L);

        TickSnapshot snapshot = factory.loadTickSnapshot(List.of(botConfig), clock.instant());
        BotContext context = factory.create(botConfig, snapshot);

        boolean retainsSignalOrders = strategy == BotStrategyType.PANIC || strategy == BotStrategyType.MOMENTUM;
        assertEquals(retainsSignalOrders ? 400_000_000L : 408_000_000L, context.availableBalanceUnit());
        assertEquals(retainsSignalOrders ? 30L : 40L, context.availableQuantity());
        assertEquals(40L, snapshot.assetMap().get(BOT_ID).quantity());
    }

    @Test
    @DisplayName("정산 경기와 그 뒤 뉴스 이력을 fold해 VALUE 봇 E[s]를 공급한다")
    void foldsSettledPayoutAndActiveNewsIntoEsRelativeMilli() {
        BotConfig botConfig = botConfig(null);
        Player player = botConfig.getPlayer();
        DividendPayoutRepository.SettledExpectationHistory payout = mock(
                DividendPayoutRepository.SettledExpectationHistory.class);
        PlayerMatchEventRepository.ExpectationNewsHistory injury = mock(
                PlayerMatchEventRepository.ExpectationNewsHistory.class);
        when(botConfig.getStrategy()).thenReturn(BotStrategyType.VALUE);
        when(botConfig.getParams()).thenReturn("""
                {"latencySec":0,"alpha":0.10,
                 "newsFactorMilli":{"INJURY":900,"SUSPENSION":950,"RETURN":1050}}
                """);
        when(player.getEs0BaselineMilli()).thenReturn(1_000L);
        when(payout.getPayoutId()).thenReturn(1L);
        when(payout.getPlayerId()).thenReturn(PLAYER_ID);
        when(payout.getStatScoreMilli()).thenReturn(1_500L);
        when(payout.getDifficultyWeightMilli()).thenReturn(1_000L);
        when(payout.getKickoffAt()).thenReturn(STARTED_AT);
        when(injury.getEventId()).thenReturn(2L);
        when(injury.getPlayerId()).thenReturn(PLAYER_ID);
        when(injury.getEventType()).thenReturn(EventType.INJURY.name());
        when(injury.getReceivedAt()).thenReturn(STARTED_AT.plusSeconds(1));
        when(dividendPayoutRepository.findSettledExpectationHistoryByPlayerIdIn(
                List.of(PLAYER_ID), STARTED_AT)).thenReturn(List.of(payout));
        when(eventRepository.findActiveExpectationNewsHistoryByPlayerIdIn(List.of(PLAYER_ID)))
                .thenReturn(List.of(injury));
        when(eventRepository.findAll()).thenReturn(List.of());
        stubWallet();

        TickSnapshot snapshot = factory.loadTickSnapshot(List.of(botConfig), clock.instant());
        BotContext context = factory.create(botConfig, snapshot);

        // 1,000 → 경기 EWMA(α=10%, s_obs=1,500) 1,050 → 부상 뉴스 ×0.90 = 945.
        assertEquals(945L, snapshot.esRelativeMilliMap().get(
                new PlayerAlphaKey(PLAYER_ID, 1_000)));
        assertEquals(945L, context.esRelativeMilli());
    }
    @Test
    @DisplayName("한 선수의 기준가를 loadTickSnapshot 호출마다 한 번씩 기록한다")
    void recordsReferencePriceOncePerTick() {
        BotConfig botConfig = botConfig(null);
        when(botConfig.getParams()).thenReturn(new ObjectMapper().createObjectNode()
                .put("latencySec", 0)
                .put("lookbackTicks", 2)
                .toString());
        Trade firstTrade = mock(Trade.class);
        Trade secondTrade = mock(Trade.class);
        when(firstTrade.getPlayerId()).thenReturn(PLAYER_ID);
        when(firstTrade.getPrice()).thenReturn(10_000L);
        when(secondTrade.getPlayerId()).thenReturn(PLAYER_ID);
        when(secondTrade.getPrice()).thenReturn(10_200L);
        when(tradeRepository.findAll()).thenReturn(List.of(firstTrade), List.of(secondTrade));
        when(eventRepository.findAll()).thenReturn(List.of());
        stubWallet();

        factory.loadTickSnapshot(List.of(botConfig), clock.instant());
        TickSnapshot secondTick = factory.loadTickSnapshot(List.of(botConfig), clock.instant());

        assertEquals(
                List.of(10_000L, 10_200L),
                secondTick.referencePriceHistoryMap().get(PLAYER_ID)
        );
    }

    @Test
    @DisplayName("담당 선수의 뉴스와 출전 경기 전체 이벤트를 중복 없이 노출한다")
    void exposesPlayerNewsAndWholeFixtureWithoutDuplicates() {
        BotConfig botConfig = botConfig(null);
        EventSnapshot ownEvent = event(
                1L, 900L, PLAYER_ID, EventType.GOAL, EXTERNAL_PLAYER_ID, 50L, STARTED_AT);
        EventSnapshot teammateEvent = event(
                2L, 900L, null, EventType.ASSIST, 777L, 50L, STARTED_AT);
        EventSnapshot news = event(
                3L, null, PLAYER_ID, EventType.INJURY, EXTERNAL_PLAYER_ID, null, STARTED_AT);

        BotContext context = factory.create(
                botConfig,
                snapshot(STARTED_AT.plusSeconds(300), List.of(ownEvent, teammateEvent, news), Map.of())
        );

        Set<Long> eventIdSet = context.visibleEvents().stream()
                .map(BotVisibleEvent::eventId)
                .collect(Collectors.toSet());
        assertEquals(Set.of(1L, 2L, 3L), eventIdSet);
        assertEquals(eventIdSet.size(), context.visibleEvents().size());
    }

    @Test
    @DisplayName("한 번 노출한 이벤트는 다음 틱에 다시 노출하지 않는다")
    void excludesSeenEventFromNextTick() {
        BotConfig botConfig = botConfig(null);
        TickSnapshot snapshot = snapshot(
                STARTED_AT.plusSeconds(300),
                List.of(event(1L, null, PLAYER_ID, EventType.INJURY,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT)),
                Map.of()
        );

        assertEquals(List.of(1L), factory.create(botConfig, snapshot).visibleEvents().stream()
                .map(BotVisibleEvent::eventId)
                .toList());
        assertEquals(List.of(), factory.create(botConfig, snapshot).visibleEvents());
    }

    @Test
    @DisplayName("수기 보충 뒤 API가 복구해 같은 사건을 보내도 봇에는 한 번만 노출한다")
    void deduplicatesSameIncidentAcrossManualAndApiRecovery() {
        BotConfig botConfig = botConfig(null);
        EventSnapshot manualGoal = event(
                10L, 900L, PLAYER_ID, EventType.GOAL,
                EXTERNAL_PLAYER_ID, 50L, 64, STARTED_AT);
        EventSnapshot recoveredApiGoal = event(
                11L, 900L, PLAYER_ID, EventType.GOAL,
                EXTERNAL_PLAYER_ID, 50L, 64, STARTED_AT.plusSeconds(1));

        BotContext context = factory.create(
                botConfig,
                snapshot(STARTED_AT.plusSeconds(300),
                        List.of(manualGoal, recoveredApiGoal), Map.of())
        );

        assertEquals(1, context.visibleEvents().size());
        assertEquals(EventType.GOAL, context.visibleEvents().getFirst().eventType());
    }

    @Test
    @DisplayName("같은 선수가 30분과 64분에 넣은 두 골은 둘 다 노출한다")
    void exposesTwoGoalsBySamePlayerAtDifferentMinutes() {
        BotConfig botConfig = botConfig(null);
        EventSnapshot minute30 = event(
                12L, 900L, PLAYER_ID, EventType.GOAL,
                EXTERNAL_PLAYER_ID, 50L, 30, STARTED_AT);
        EventSnapshot minute64 = event(
                13L, 900L, PLAYER_ID, EventType.GOAL,
                EXTERNAL_PLAYER_ID, 50L, 64, STARTED_AT.plusSeconds(1));

        BotContext context = factory.create(
                botConfig,
                snapshot(STARTED_AT.plusSeconds(300), List.of(minute30, minute64), Map.of())
        );

        assertEquals(List.of(12L, 13L), context.visibleEvents().stream()
                .map(BotVisibleEvent::eventId)
                .toList());
    }

    @Test
    @DisplayName("같은 선수의 추가시간 두 골(90+2, 90+5)은 둘 다 봇에게 보인다")
    void exposesDistinctAdditionalTimeGoalsThroughActualFlow() {
        FixtureRepository fixtureRepository = mock(FixtureRepository.class);
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        FixtureListedPlayerRepository listedPlayerRepository = mock(FixtureListedPlayerRepository.class);
        DividendService dividendService = mock(DividendService.class);
        Fixture fixture = Fixture.builder()
                .provider("API_FOOTBALL")
                .externalFixtureId("1557406")
                .externalCompetitionId(39L)
                .competition("Premier League")
                .homeExternalTeamId(47L)
                .homeTeam("Tottenham")
                .awayExternalTeamId(40L)
                .awayTeam("Liverpool")
                .kickoffAt(STARTED_AT)
                .status(FixtureStatus.LIVE)
                .build();
        ReflectionTestUtils.setField(fixture, "id", 900L);
        BotConfig botConfig = botConfig(null);
        Player player = botConfig.getPlayer();
        List<PlayerMatchEvent> savedEventList = new ArrayList<>();
        AtomicLong eventId = new AtomicLong();

        when(fixtureRepository.findById(900L)).thenReturn(java.util.Optional.of(fixture));
        when(playerRepository.findByExternalPlayerId(EXTERNAL_PLAYER_ID))
                .thenReturn(java.util.Optional.of(player));
        when(eventRepository.findActiveEventsByFixtureIdAndProvider(900L, "API_FOOTBALL"))
                .thenAnswer(invocation -> List.copyOf(savedEventList));
        when(eventRepository.existsByProviderAndExternalEventId(
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> savedEventList.stream().anyMatch(event ->
                        event.getProvider().equals(invocation.getArgument(0))
                                && event.getExternalEventId().equals(invocation.getArgument(1))));
        when(eventRepository.save(org.mockito.ArgumentMatchers.any(PlayerMatchEvent.class)))
                .thenAnswer(invocation -> {
                    PlayerMatchEvent event = invocation.getArgument(0);
                    ReflectionTestUtils.setField(event, "id", eventId.incrementAndGet());
                    savedEventList.add(event);
                    return event;
                });
        when(eventRepository.findAll()).thenAnswer(invocation -> List.copyOf(savedEventList));
        stubWallet();

        FixtureRosterService rosterService = new FixtureRosterService(
                listedPlayerRepository, fixtureRepository, playerRepository);
        EventIngestService eventIngestService = new EventIngestService(
                eventRepository, fixtureRepository, playerRepository,
                rosterService, dividendService,
                org.mockito.Mockito.mock(com.dfkef.footballstock.economy.repository.DividendEntitlementRepository.class),
                org.mockito.Mockito.mock(com.dfkef.footballstock.user.service.NotificationService.class), clock);
        ApiFootballEventProvider provider = new ApiFootballEventProvider(
                eventRepository, eventIngestService);
        JsonNode eventList = new ObjectMapper().readTree("""
                [
                  {"time":{"elapsed":90,"extra":2},"team":{"id":50},
                   "player":{"id":276,"name":"Player"},"assist":{"id":null,"name":null},
                   "type":"Goal","detail":"Normal Goal"},
                  {"time":{"elapsed":90,"extra":5},"team":{"id":50},
                   "player":{"id":276,"name":"Player"},"assist":{"id":null,"name":null},
                   "type":"Goal","detail":"Normal Goal"}
                ]
                """);

        provider.ingestSnapshot(900L, eventList);
        when(clock.instant()).thenReturn(STARTED_AT.plusSeconds(300));
        BotContext context = factory.create(
                botConfig, factory.loadTickSnapshot(List.of(botConfig), clock.instant()));

        when(botConfig.getStrategy()).thenReturn(BotStrategyType.PANIC);
        BotContext managedContext = factory.createForOrderDecision(botConfig, factory.loadTickSnapshot(List.of(botConfig), clock.instant()), true);

        assertEquals(2, savedEventList.size());
        assertEquals(2, context.visibleEvents().size());
        assertEquals(2, managedContext.visibleEvents().size());
    }

    @Test
    @DisplayName("다른 봇이 본 이벤트도 이 봇에게는 처음 한 번 노출한다")
    void keepsSeenEventsSeparateForEachBot() {
        BotConfig firstBot = botConfig(BOT_ID, null, 0L);
        BotConfig secondBot = botConfig(OTHER_BOT_ID, null, 0L);
        TickSnapshot snapshot = new TickSnapshot(
                STARTED_AT.plusSeconds(300),
                Map.of(
                        BOT_ID, new AssetSnapshot(100_000L, 0L),
                        OTHER_BOT_ID, new AssetSnapshot(100_000L, 0L)
                ),
                Map.of(),
                Map.of(),
                Map.of(PLAYER_ID, LISTING_PRICE_PT),
                List.of(event(1L, null, PLAYER_ID, EventType.INJURY,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT)),
                Map.of(),
                Map.of(),
                0
        );

        assertEquals(List.of(1L), factory.create(firstBot, snapshot).visibleEvents().stream()
                .map(BotVisibleEvent::eventId)
                .toList());
        assertEquals(List.of(1L), factory.create(secondBot, snapshot).visibleEvents().stream()
                .map(BotVisibleEvent::eventId)
                .toList());
    }

    @Test
    @DisplayName("봇이 재활성화되기 전에 수신한 이벤트는 신규 노출하지 않는다")
    void excludesEventBeforeStatusChangedAt() {
        BotConfig botConfig = botConfig(STARTED_AT.plusSeconds(60));
        List<EventSnapshot> events = List.of(
                event(1L, null, PLAYER_ID, EventType.INJURY,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT.plusSeconds(59)),
                event(2L, null, PLAYER_ID, EventType.RETURN,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT.plusSeconds(60))
        );

        BotContext context = factory.create(
                botConfig,
                snapshot(STARTED_AT.plusSeconds(300), events, Map.of())
        );

        assertEquals(List.of(2L), context.visibleEvents().stream()
                .map(BotVisibleEvent::eventId)
                .toList());
    }

    @Test
    @DisplayName("서버 기동 전에 수신한 이벤트는 상태 변경 시각이 없어도 노출하지 않는다")
    void excludesEventBeforeServerStartedAt() {
        BotConfig botConfig = botConfig(null);
        List<EventSnapshot> events = List.of(
                event(1L, null, PLAYER_ID, EventType.INJURY,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT.minusSeconds(1)),
                event(2L, null, PLAYER_ID, EventType.RETURN,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT)
        );

        BotContext context = factory.create(
                botConfig,
                snapshot(STARTED_AT.plusSeconds(300), events, Map.of())
        );

        assertEquals(List.of(2L), context.visibleEvents().stream()
                .map(BotVisibleEvent::eventId)
                .toList());
    }

    @Test
    @DisplayName("이벤트는 반응 지연과 결정론적 지터가 모두 지난 뒤 노출한다")
    void appliesReactionLatencyBeforeExposure() {
        BotConfig botConfig = botConfig(BOT_ID, null, 30L);
        List<EventSnapshot> events = List.of(
                event(1L, null, PLAYER_ID, EventType.INJURY,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT)
        );

        BotContext beforeVisibleAt = factory.create(
                botConfig,
                snapshot(STARTED_AT.plusSeconds(75), events, Map.of())
        );
        BotContext atVisibleAt = factory.create(
                botConfig,
                snapshot(STARTED_AT.plusSeconds(76), events, Map.of())
        );

        assertEquals(List.of(), beforeVisibleAt.visibleEvents());
        assertEquals(List.of(1L), atVisibleAt.visibleEvents().stream()
                .map(BotVisibleEvent::eventId)
                .toList());
    }

    @Test
    @DisplayName("담당 선수의 최신 평점과 당시 팀 ID를 BotContext에 전달한다")
    void suppliesLatestRatingAndFixtureTeam() {
        BotConfig botConfig = botConfig(null);
        Map<RatingKey, RatingSnapshot> ratings = Map.of(
                new RatingKey(900L, EXTERNAL_PLAYER_ID, "snapshot-1"),
                new RatingSnapshot(50L, 8_100, STARTED_AT.plusSeconds(1))
        );

        BotContext context = factory.create(
                botConfig,
                snapshot(STARTED_AT.plusSeconds(300), List.of(), ratings)
        );

        assertEquals(50L, context.externalTeamId());
        assertEquals(8_100, context.ratingMilli());
    }

    @Test
    @DisplayName("새 평점이 없는 틱에도 직전 경기·팀을 유지해 새 상대 골을 판단한다")
    void retainsFixtureTeamForOpponentGoalWithoutNewRating() {
        BotConfig botConfig = botConfig(null);
        when(botConfig.getParams()).thenReturn(
                "{\"dumpRate\":0.05,\"dumpPortion\":0.30,\"buyPortion\":0.05,"
                        + "\"recovery\":0.05,\"latencySec\":0}");
        TickSnapshot ratingTick = snapshot(
                STARTED_AT.plusSeconds(300), List.of(), rating("rating-1", 6_800));
        factory.create(botConfig, ratingTick);
        EventSnapshot opponentGoal = event(
                20L, 900L, null, EventType.GOAL, 777L, 51L,
                STARTED_AT.plusSeconds(301));

        BotContext eventTickContext = factory.create(
                botConfig,
                snapshot(STARTED_AT.plusSeconds(400), List.of(opponentGoal), Map.of())
        );

        assertEquals(50L, eventTickContext.externalTeamId());
        assertEquals(OrderSide.SELL,
                new PanicStrategy().evaluate(eventTickContext).newOrders().getFirst().side());
    }

    @Test
    @DisplayName("평점 없음은 첫 유효 평점 관측과 워터마크를 소모하지 않는다")
    void missingRatingDoesNotConsumeFirstValidObservation() {
        BotConfig botConfig = botConfig(null);
        TickSnapshot missing = snapshot(
                STARTED_AT.plusSeconds(300), List.of(), rating("missing", null));
        TickSnapshot firstValid = snapshot(
                STARTED_AT.plusSeconds(301), List.of(), rating("first-valid", 6_550));

        BotContext missingContext = factory.create(botConfig, missing);
        BotContext firstValidContext = factory.create(botConfig, firstValid);

        assertNull(missingContext.ratingMilli());
        assertEquals(6_550, firstValidContext.ratingMilli());
        // 평점 없음은 관측이 아니므로 6.55가 첫 관측이다 — 기억을 6.55에서 시작해 주문 없이 기준만 세운다.
        assertEquals(6_550, firstValidContext.buyRatingUpperBoundMilli());
        assertEquals(6_550, firstValidContext.sellRatingLowerBoundMilli());
    }

    @Test
    @DisplayName("같은 스냅샷은 봇별로 한 번만 소비하고 다른 ID의 같은 평점은 다시 소비한다")
    void consumesEachRatingSnapshotOncePerBot() {
        BotConfig firstBot = botConfig(null);
        BotConfig secondBot = botConfig(OTHER_BOT_ID, null, 0L);
        lifecycle.updateRating(900L, EXTERNAL_PLAYER_ID, 50L, 7_350, "snapshot-1", STARTED_AT);
        lifecycle.updateRating(900L, EXTERNAL_PLAYER_ID, 50L, 9_000, "snapshot-1", STARTED_AT);
        lifecycle.updateRating(900L, EXTERNAL_PLAYER_ID, 50L, 7_350, "snapshot-2", STARTED_AT.plusSeconds(1));

        Map<RatingKey, RatingSnapshot> ratings = factory.loadTickSnapshot(List.of(), clock.instant()).ratingMap();
        TickSnapshot snapshot = new TickSnapshot(
                STARTED_AT.plusSeconds(300),
                Map.of(BOT_ID, new AssetSnapshot(100_000L, 0L),
                        OTHER_BOT_ID, new AssetSnapshot(100_000L, 0L)),
                Map.of(), Map.of(), Map.of(PLAYER_ID, LISTING_PRICE_PT), List.of(), Map.of(), ratings, 0);

        assertEquals(2, ratings.size());
        for (BotConfig botConfig : List.of(firstBot, secondBot)) {
            assertEquals(7_350, factory.create(botConfig, snapshot).ratingMilli());
            assertEquals(7_350, factory.create(botConfig, snapshot).ratingMilli());
            assertNull(factory.create(botConfig, snapshot).ratingMilli());
        }
    }

    @Test
    @DisplayName("FT 평점을 55초 뒤에도 보존해 느린 봇이 지연 후 한 번 읽는다")
    void retainsClosingRatingForDelayedBot() {
        BotConfig botConfig = botConfig(BOT_ID, null, 120L);
        lifecycle.updateRating(900L, EXTERNAL_PLAYER_ID, 50L, 7_180, "final", STARTED_AT);
        lifecycle.markFixtureClosing(900L, STARTED_AT);

        // 기존 삭제 시각에 틱을 돌려도, 아직 못 본 마지막 평점이 사라지면 안 된다.
        when(clock.instant()).thenReturn(STARTED_AT.plusSeconds(55));
        TickSnapshot waiting = factory.loadTickSnapshot(List.of(), clock.instant());
        assertNull(factory.create(botConfig,
                snapshot(waiting.now(), List.of(), waiting.ratingMap())).ratingMilli());

        // 최대 기본 지연 120초 + 지터 59초 이후의 실행에서도 마지막 평점을 읽는다.
        when(clock.instant()).thenReturn(STARTED_AT.plusSeconds(185));
        TickSnapshot loaded = factory.loadTickSnapshot(List.of(), clock.instant());
        TickSnapshot visible = snapshot(loaded.now(), List.of(), loaded.ratingMap());
        assertEquals(7_180, factory.create(botConfig, visible).ratingMilli());
        assertNull(factory.create(botConfig, visible).ratingMilli());
    }

    @Test
    @DisplayName("종료 평점은 5분 경계에서만 정리하고 LIVE 경기의 평점은 유지한다")
    void clearsClosingRatingAfterFiveMinutes() {
        lifecycle.updateRating(900L, EXTERNAL_PLAYER_ID, 50L, 7_180, "final", STARTED_AT);
        lifecycle.updateRating(901L, EXTERNAL_PLAYER_ID, 50L, 7_500, "live", STARTED_AT);
        lifecycle.markFixtureClosing(900L, STARTED_AT);
        // 중복 종료 신호로 최초 보존 만료 시각이 뒤로 밀리지 않는다.
        lifecycle.markFixtureClosing(900L, STARTED_AT.plusSeconds(100));

        when(clock.instant()).thenReturn(STARTED_AT.plusSeconds(299));
        lifecycle.clearExpiredClosingFixtures(clock.instant(), List.of());
        assertEquals(2, factory.loadTickSnapshot(List.of(), clock.instant()).ratingMap().size());

        when(clock.instant()).thenReturn(STARTED_AT.plusSeconds(300));
        lifecycle.clearExpiredClosingFixtures(clock.instant(), List.of());
        assertEquals(Set.of(new RatingKey(901L, EXTERNAL_PLAYER_ID, "live")),
                factory.loadTickSnapshot(List.of(), clock.instant()).ratingMap().keySet());
    }

    @Test
    @DisplayName("종료 대기 중에는 새 평점을 추가하지 않고 마지막 수신값만 유지한다")
    void rejectsNewRatingWhileClosing() {
        lifecycle.updateRating(900L, EXTERNAL_PLAYER_ID, 50L, 7_180, "final", STARTED_AT);
        lifecycle.markFixtureClosing(900L, STARTED_AT);
        lifecycle.updateRating(900L, EXTERNAL_PLAYER_ID, 50L, 9_000, "late", STARTED_AT.plusSeconds(60));

        when(clock.instant()).thenReturn(STARTED_AT.plusSeconds(120));
        assertEquals(Map.of(new RatingKey(900L, EXTERNAL_PLAYER_ID, "final"),
                        new RatingSnapshot(50L, 7_180, STARTED_AT)),
                factory.loadTickSnapshot(List.of(), clock.instant()).ratingMap());
    }

    @Test
    @DisplayName("지터 때문에 늦게 풀린 앞선 이벤트도 다음 틱에서 유실 없이 노출한다")
    void exposesEarlierEventAfterLaterEventWhenJitterReversesOrder() {
        BotConfig botConfig = botConfig(null);
        List<EventSnapshot> events = List.of(
                event(1L, null, PLAYER_ID, EventType.GOAL,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT),
                event(100L, null, PLAYER_ID, EventType.ASSIST,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT.plusSeconds(10))
        );

        BotContext firstTick = factory.create(
                botConfig,
                snapshot(STARTED_AT.plusSeconds(40), events, Map.of())
        );
        BotContext secondTick = factory.create(
                botConfig,
                snapshot(STARTED_AT.plusSeconds(50), events, Map.of())
        );

        assertEquals(List.of(100L), firstTick.visibleEvents().stream()
                .map(BotVisibleEvent::eventId)
                .toList());
        assertEquals(List.of(1L), secondTick.visibleEvents().stream()
                .map(BotVisibleEvent::eventId)
                .toList());
    }

    @Test
    @DisplayName("VAR_CANCEL에는 취소된 원본 타입과 선수 ID를 평탄화해 전달한다")
    void flattensSupersededEventIntoVarCancel() {
        BotConfig botConfig = botConfig(null);
        Player player = botConfig.getPlayer();
        PlayerMatchEvent original = mock(PlayerMatchEvent.class);
        PlayerMatchEvent cancellation = mock(PlayerMatchEvent.class);

        when(original.getId()).thenReturn(11L);
        when(original.getEventType()).thenReturn(EventType.GOAL);
        when(original.getExternalPlayerId()).thenReturn(999L);
        when(cancellation.getId()).thenReturn(12L);
        when(cancellation.getPlayer()).thenReturn(player);
        when(cancellation.getEventType()).thenReturn(EventType.VAR_CANCEL);
        when(cancellation.getExternalPlayerId()).thenReturn(EXTERNAL_PLAYER_ID);
        when(cancellation.getExternalTeamId()).thenReturn(null);
        when(cancellation.getSupersedesEvent()).thenReturn(original);
        when(cancellation.getReceivedAt()).thenReturn(STARTED_AT);
        when(eventRepository.findAll()).thenReturn(List.of(original, cancellation));
        stubWallet();

        TickSnapshot loaded = factory.loadTickSnapshot(List.of(botConfig), clock.instant());
        BotContext context = factory.create(botConfig, new TickSnapshot(
                STARTED_AT.plusSeconds(300),
                loaded.assetMap(), loaded.referencePriceMap(), loaded.referencePriceHistoryMap(),
                loaded.listingPriceMap(),
                loaded.activeEventList(), loaded.esRelativeMilliMap(), loaded.ratingMap(), 0
        ));

        assertEquals(
                List.of(new BotVisibleEvent(
                        12L, EventType.VAR_CANCEL, EXTERNAL_PLAYER_ID, null,
                        EventType.GOAL, 999L)),
                context.visibleEvents()
        );
    }

    private BotConfig botConfig(Instant statusChangedAt) {
        return botConfig(BOT_ID, statusChangedAt, 0L);
    }

    private BotConfig botConfig(long botId, Instant statusChangedAt, long latencySec) {
        BotConfig botConfig = mock(BotConfig.class);
        Player player = mock(Player.class);
        when(botConfig.getBotId()).thenReturn(botId);
        when(botConfig.getPlayer()).thenReturn(player);
        when(botConfig.getParams()).thenReturn(
                "{\"dumpRate\":0.05,\"dumpPortion\":0.30,\"buyPortion\":0.05,"
                        + "\"recovery\":0.05,\"latencySec\":" + latencySec + "}");
        when(botConfig.getStatusChangedAt()).thenReturn(statusChangedAt);
        when(player.getId()).thenReturn(PLAYER_ID);
        when(player.getExternalPlayerId()).thenReturn(EXTERNAL_PLAYER_ID);
        when(player.getListingPrice()).thenReturn(LISTING_PRICE_PT);
        return botConfig;
    }

    private void stubWallet() {
        Wallet wallet = mock(Wallet.class);
        when(walletRepository.findAllById(List.of(BOT_ID))).thenReturn(List.of(wallet));
        when(wallet.getMemberId()).thenReturn(BOT_ID);
    }

    private static TickSnapshot snapshot(
            Instant now,
            List<EventSnapshot> events,
            Map<RatingKey, RatingSnapshot> ratings
    ) {
        return new TickSnapshot(
                now,
                Map.of(BOT_ID, new AssetSnapshot(408_000_000L, 40L)),
                Map.of(),
                Map.of(),
                Map.of(PLAYER_ID, LISTING_PRICE_PT),
                events,
                Map.of(),
                ratings,
                0
        );
    }

    private static Map<RatingKey, RatingSnapshot> rating(
            String ratingSnapshotId,
            Integer ratingMilli
    ) {
        return Map.of(
                new RatingKey(900L, EXTERNAL_PLAYER_ID, ratingSnapshotId),
                new RatingSnapshot(50L, ratingMilli, STARTED_AT)
        );
    }

    private static EventSnapshot event(
            long eventId,
            Long fixtureId,
            Long playerId,
            EventType eventType,
            Long externalPlayerId,
            Long externalTeamId,
            Instant receivedAt
    ) {
        return new EventSnapshot(
                eventId, fixtureId, playerId, eventType, externalPlayerId, externalTeamId,
                null, null, receivedAt
        );
    }

    private static EventSnapshot event(
            long eventId,
            Long fixtureId,
            Long playerId,
            EventType eventType,
            Long externalPlayerId,
            Long externalTeamId,
            Integer minute,
            Instant receivedAt
    ) {
        return new EventSnapshot(
                eventId, fixtureId, playerId, eventType, externalPlayerId, externalTeamId,
                null, null, minute, receivedAt
        );
    }
}
