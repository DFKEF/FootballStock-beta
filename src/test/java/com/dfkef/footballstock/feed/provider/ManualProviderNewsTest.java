package com.dfkef.footballstock.feed.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
import com.dfkef.footballstock.bot.strategy.BotExpectationCalculator;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.feed.service.FixtureRosterService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.domain.HoldingId;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import com.dfkef.footballstock.feed.provider.dto.NormalizedEvent;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.TickSnapshot;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

class ManualProviderNewsTest {

    @Test
    @DisplayName("전체 선수 스탯 없이 수기 경기 이벤트 한 건만 원래 경기 ID에 보충한다")
    void submitsSingleManualFixtureEventWithoutStats() {
        EventIngestService eventIngestService = mock(EventIngestService.class);
        ManualProvider provider = new ManualProvider(eventIngestService);
        NormalizedEvent request = new NormalizedEvent(
                "UNTRUSTED", "manual-goal-1", 999L, 276L, 50L,
                "E. Haaland", EventType.GOAL, 64, null);

        provider.submitEvent(7L, request);

        ArgumentCaptor<NormalizedEvent> captor = ArgumentCaptor.forClass(NormalizedEvent.class);
        verify(eventIngestService).ingest(captor.capture());
        NormalizedEvent event = captor.getValue();
        assertEquals("MANUAL", event.provider());
        assertEquals(7L, event.fixtureId());
        assertEquals("manual-goal-1", event.externalEventId());
        assertEquals(EventType.GOAL, event.eventType());
        assertEquals(64, event.minute());
    }

    @Test
    @DisplayName("수기 뉴스는 MANUAL 출처이며 경기와 팀 없이 수집 경로로 전달한다")
    void submitsManualNewsWithoutFixtureOrTeam() {
        EventIngestService eventIngestService = mock(EventIngestService.class);
        ManualProvider provider = new ManualProvider(eventIngestService);
        NormalizedEvent request = new NormalizedEvent(
                "UNTRUSTED", "news-1", 99L, 999L, 50L,
                "E. Haaland", EventType.INJURY, 10, null);

        provider.submitNews(276L, request);

        ArgumentCaptor<NormalizedEvent> captor = ArgumentCaptor.forClass(NormalizedEvent.class);
        verify(eventIngestService).ingest(captor.capture());
        NormalizedEvent news = captor.getValue();
        assertEquals("MANUAL", news.provider());
        assertEquals(276L, news.externalPlayerId());
        assertNull(news.fixtureId());
        assertNull(news.externalTeamId());
        assertNull(news.minute());
    }

    @Test
    @DisplayName("저장된 수기 뉴스는 담당 선수 봇에게 한 번만 노출한다")
    void exposesStoredNewsOnlyOnce() {
        Instant startedAt = Instant.parse("2026-08-13T12:00:00Z");
        Clock clock = Clock.fixed(startedAt, java.time.ZoneOffset.UTC);

        PlayerMatchEventRepository eventRepository = mock(PlayerMatchEventRepository.class);
        DividendPayoutRepository dividendPayoutRepository = mock(DividendPayoutRepository.class);
        FixtureRepository fixtureRepository = mock(FixtureRepository.class);
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        DividendService dividendService = mock(DividendService.class);
        TradeRepository tradeRepository = mock(TradeRepository.class);
        HoldingRepository holdingRepository = mock(HoldingRepository.class);
        WalletRepository walletRepository = mock(WalletRepository.class);
        MarketConfigService marketConfigService = mock(MarketConfigService.class);
        Player player = mock(Player.class);
        Wallet wallet = mock(Wallet.class);
        BotConfig botConfig = mock(BotConfig.class);

        when(player.getId()).thenReturn(7L);
        when(player.getExternalPlayerId()).thenReturn(276L);
        when(player.getListingPrice()).thenReturn(10_000L);
        when(playerRepository.findByExternalPlayerId(276L)).thenReturn(Optional.of(player));
        when(botConfig.getBotId()).thenReturn(44L);
        when(botConfig.getPlayer()).thenReturn(player);
        when(botConfig.getParams()).thenReturn("{\"latencySec\":0}");
        when(botConfig.getStatusChangedAt()).thenReturn(startedAt);
        when(wallet.getMemberId()).thenReturn(44L);
        when(wallet.getBalance()).thenReturn(100_000L);
        when(walletRepository.findAllById(List.of(44L))).thenReturn(List.of(wallet));
        when(holdingRepository.findAllById(List.of(new HoldingId(44L, 7L))))
                .thenReturn(List.of());
        when(tradeRepository.findAll()).thenReturn(List.of());
        when(eventRepository.save(org.mockito.ArgumentMatchers.any(PlayerMatchEvent.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        EventIngestService eventIngestService = new EventIngestService(
                eventRepository, fixtureRepository, playerRepository,
                mock(FixtureRosterService.class), dividendService,
                org.mockito.Mockito.mock(com.dfkef.footballstock.economy.repository.DividendEntitlementRepository.class),
                org.mockito.Mockito.mock(com.dfkef.footballstock.user.service.NotificationService.class), clock);
        BotInputLifecycle lifecycle = new BotInputLifecycle(mock(com.dfkef.footballstock.bot.repository.BotInputObservationRepository.class), clock);
        BotContextFactory contextFactory = new BotContextFactory(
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
                mock(com.dfkef.footballstock.bot.repository.PanicBotStateRepository.class),
                mock(com.dfkef.footballstock.bot.repository.BotInputObservationRepository.class),
                mock(com.dfkef.footballstock.market.repository.OrderRepository.class),
                mock(com.dfkef.footballstock.market.repository.PriceCandleRepository.class));
        lifecycle.initialize();
        ManualProvider provider = new ManualProvider(eventIngestService);

        provider.submitNews(276L, new NormalizedEvent(
                "IGNORED", "news-1", null, null, null,
                "E. Haaland", EventType.INJURY, null, null));

        ArgumentCaptor<PlayerMatchEvent> savedCaptor = ArgumentCaptor.forClass(PlayerMatchEvent.class);
        verify(eventRepository).save(savedCaptor.capture());
        PlayerMatchEvent savedNews = savedCaptor.getValue();
        assertEquals("MANUAL", savedNews.getProvider());
        assertNull(savedNews.getFixture());
        assertNull(savedNews.getExternalTeamId());
        // hash(botId=44, eventId=75)의 지터는 0초라 실제 대기 없이 즉시 노출된다.
        ReflectionTestUtils.setField(savedNews, "id", 75L);
        when(eventRepository.findAll()).thenReturn(List.of(savedNews));

        TickSnapshot firstSnapshot = contextFactory.loadTickSnapshot(List.of(botConfig), clock.instant());
        BotContext firstContext = contextFactory.create(botConfig, firstSnapshot);
        TickSnapshot secondSnapshot = contextFactory.loadTickSnapshot(List.of(botConfig), clock.instant());
        BotContext secondContext = contextFactory.create(botConfig, secondSnapshot);

        assertEquals(1, firstContext.visibleEvents().size());
        assertEquals(EventType.INJURY, firstContext.visibleEvents().getFirst().eventType());
        assertTrue(secondContext.visibleEvents().isEmpty());
    }
}
