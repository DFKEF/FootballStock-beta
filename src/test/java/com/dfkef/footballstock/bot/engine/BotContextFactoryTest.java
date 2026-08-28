package com.dfkef.footballstock.bot.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.strategy.BotExpectationCalculator;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

    @Test
    @DisplayName("예약분을 포함한 총 현금과 총 보유량을 BotContext에 담는다")
    void includesAssetsReleasedByCancel() {
        BotConfig botConfig = botConfig(null);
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

        BotContextFactory factory = factory();
        BotContext context = factory.create(botConfig, factory.loadTickSnapshot(List.of(botConfig)));

        assertEquals(408_000_000L, context.availableBalanceUnit());
        assertEquals(40L, context.availableQuantity());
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
        when(botConfig.getStrategy()).thenReturn("VALUE");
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

        BotContextFactory factory = factory();
        BotContextFactory.TickSnapshot snapshot = factory.loadTickSnapshot(List.of(botConfig));
        BotContext context = factory.create(botConfig, snapshot);

        // 1,000 → 경기 EWMA(α=10%, s_obs=1,500) 1,050 → 부상 뉴스 ×0.90 = 945.
        assertEquals(945L, snapshot.esRelativeMilliMap().get(
                new BotContextFactory.PlayerAlphaKey(PLAYER_ID, 1_000)));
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

        BotContextFactory factory = factory();
        factory.loadTickSnapshot(List.of(botConfig));
        BotContextFactory.TickSnapshot secondTick = factory.loadTickSnapshot(List.of(botConfig));

        assertEquals(
                List.of(10_000L, 10_200L),
                secondTick.referencePriceHistoryMap().get(PLAYER_ID)
        );
    }

    @Test
    @DisplayName("담당 선수의 뉴스와 출전 경기 전체 이벤트를 중복 없이 노출한다")
    void exposesPlayerNewsAndWholeFixtureWithoutDuplicates() {
        BotConfig botConfig = botConfig(null);
        BotContextFactory.EventSnapshot ownEvent = event(
                1L, 900L, PLAYER_ID, EventType.GOAL, EXTERNAL_PLAYER_ID, 50L, STARTED_AT);
        BotContextFactory.EventSnapshot teammateEvent = event(
                2L, 900L, null, EventType.ASSIST, 777L, 50L, STARTED_AT);
        BotContextFactory.EventSnapshot news = event(
                3L, null, PLAYER_ID, EventType.INJURY, EXTERNAL_PLAYER_ID, null, STARTED_AT);

        BotContext context = factory().create(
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
        BotContextFactory factory = factory();
        BotContextFactory.TickSnapshot snapshot = snapshot(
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
    @DisplayName("다른 봇이 본 이벤트도 이 봇에게는 처음 한 번 노출한다")
    void keepsSeenEventsSeparateForEachBot() {
        BotConfig firstBot = botConfig(BOT_ID, null, 0L);
        BotConfig secondBot = botConfig(OTHER_BOT_ID, null, 0L);
        BotContextFactory factory = factory();
        BotContextFactory.TickSnapshot snapshot = new BotContextFactory.TickSnapshot(
                STARTED_AT.plusSeconds(300),
                Map.of(
                        BOT_ID, new BotContextFactory.AssetSnapshot(100_000L, 0L),
                        OTHER_BOT_ID, new BotContextFactory.AssetSnapshot(100_000L, 0L)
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
        List<BotContextFactory.EventSnapshot> events = List.of(
                event(1L, null, PLAYER_ID, EventType.INJURY,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT.plusSeconds(59)),
                event(2L, null, PLAYER_ID, EventType.RETURN,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT.plusSeconds(60))
        );

        BotContext context = factory().create(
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
        List<BotContextFactory.EventSnapshot> events = List.of(
                event(1L, null, PLAYER_ID, EventType.INJURY,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT.minusSeconds(1)),
                event(2L, null, PLAYER_ID, EventType.RETURN,
                        EXTERNAL_PLAYER_ID, null, STARTED_AT)
        );

        BotContext context = factory().create(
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
        BotContextFactory factory = factory();
        List<BotContextFactory.EventSnapshot> events = List.of(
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
        Map<BotContextFactory.RatingKey, BotContextFactory.RatingSnapshot> ratings = Map.of(
                new BotContextFactory.RatingKey(900L, EXTERNAL_PLAYER_ID),
                new BotContextFactory.RatingSnapshot(50L, 8_100, STARTED_AT.plusSeconds(1))
        );

        BotContext context = factory().create(
                botConfig,
                snapshot(STARTED_AT.plusSeconds(300), List.of(), ratings)
        );

        assertEquals(50L, context.externalTeamId());
        assertEquals(8_100, context.ratingMilli());
    }

    @Test
    @DisplayName("담당 선수 ID와 초기 평점 워터마크를 전달한다")
    void suppliesInitialRatingWatermarks() {
        BotContext context = factory().create(botConfig(null),
                snapshot(STARTED_AT, List.of(), Map.of()));

        assertEquals(EXTERNAL_PLAYER_ID, context.externalPlayerId());
        assertEquals(7_500, context.buyWatermarkMilli());
        assertEquals(6_000, context.sellWatermarkMilli());
    }

    @Test
    @DisplayName("현재 평점은 다음 Context의 워터마크로 전진한다")
    void suppliesPreviousRatingWatermarks() {
        BotConfig botConfig = botConfig(null);
        BotContextFactory factory = factory();

        factory.create(botConfig, snapshot(STARTED_AT, List.of(), rating(7_800)));
        BotContext afterBuy = factory.create(
                botConfig, snapshot(STARTED_AT, List.of(), rating(5_500)));
        BotContext afterSell = factory.create(
                botConfig, snapshot(STARTED_AT, List.of(), rating(7_900)));

        assertEquals(7_800, afterBuy.buyWatermarkMilli());
        assertEquals(6_000, afterBuy.sellWatermarkMilli());
        assertEquals(7_800, afterSell.buyWatermarkMilli());
        assertEquals(5_500, afterSell.sellWatermarkMilli());
    }

    @Test
    @DisplayName("지터 때문에 늦게 풀린 앞선 이벤트도 다음 틱에서 유실 없이 노출한다")
    void exposesEarlierEventAfterLaterEventWhenJitterReversesOrder() {
        BotConfig botConfig = botConfig(null);
        BotContextFactory factory = factory();
        List<BotContextFactory.EventSnapshot> events = List.of(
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

        BotContextFactory factory = factory();
        BotContextFactory.TickSnapshot loaded = factory.loadTickSnapshot(List.of(botConfig));
        BotContext context = factory.create(botConfig, new BotContextFactory.TickSnapshot(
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

    private BotContextFactory factory() {
        return new BotContextFactory(
                eventRepository,
                dividendPayoutRepository,
                tradeRepository,
                holdingRepository,
                walletRepository,
                marketConfigService,
                new BotExpectationCalculator(),
                new ObjectMapper(),
                Clock.fixed(STARTED_AT, ZoneOffset.UTC)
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
        when(botConfig.getParams()).thenReturn("{\"latencySec\":" + latencySec + "}");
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

    private static BotContextFactory.TickSnapshot snapshot(
            Instant now,
            List<BotContextFactory.EventSnapshot> events,
            Map<BotContextFactory.RatingKey, BotContextFactory.RatingSnapshot> ratings
    ) {
        return new BotContextFactory.TickSnapshot(
                now,
                Map.of(BOT_ID, new BotContextFactory.AssetSnapshot(408_000_000L, 40L)),
                Map.of(),
                Map.of(),
                Map.of(PLAYER_ID, LISTING_PRICE_PT),
                events,
                Map.of(),
                ratings,
                0
        );
    }

    private static Map<BotContextFactory.RatingKey, BotContextFactory.RatingSnapshot> rating(
            int ratingMilli
    ) {
        return Map.of(
                new BotContextFactory.RatingKey(900L, EXTERNAL_PLAYER_ID),
                new BotContextFactory.RatingSnapshot(50L, ratingMilli, STARTED_AT)
        );
    }

    private static BotContextFactory.EventSnapshot event(
            long eventId,
            Long fixtureId,
            Long playerId,
            EventType eventType,
            Long externalPlayerId,
            Long externalTeamId,
            Instant receivedAt
    ) {
        return new BotContextFactory.EventSnapshot(
                eventId, fixtureId, playerId, eventType, externalPlayerId, externalTeamId,
                null, null, receivedAt
        );
    }
}
