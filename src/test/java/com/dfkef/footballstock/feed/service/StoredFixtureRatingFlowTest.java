package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.AssetSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.EventSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.RatingKey;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.RatingSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.TickSnapshot;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
import com.dfkef.footballstock.bot.strategy.BotExpectationCalculator;
import com.dfkef.footballstock.bot.strategy.PanicStrategy;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballMatchStatProvider;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.FixtureSnapshot;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 저장된 fixture 1557406 응답을 실제 라이브 폴링 → 실제 선수 스탯 변환 → 실제 봇 메모리로 흘려,
 * 평점 제외 규칙이 봇 판단에 무엇을 남기는지 검증한다.
 * <p>
 * 외부 API 응답(fetchByIds)과 저장소만 통제한다. 폴링·변환·봇 메모리의 결과는 미리 지정하지 않는다.
 */
class StoredFixtureRatingFlowTest {

    private static final Path FIXTURE_DIRECTORY = Path.of("docs", "example_json", "Fixture", "1557406");
    private static final Instant NOW = Instant.parse("2026-08-13T12:00:00Z");
    private static final long FIXTURE_ID = 1L;
    private static final String EXTERNAL_FIXTURE_ID = "1557406";
    private static final long TOTTENHAM_TEAM_ID = 47L;
    private static final long EVERTON_TEAM_ID = 45L;
    private static final long BERGVALL_EXTERNAL_ID = 347316L;
    private static final long BOT_ID = 44L;
    private static final long PLAYER_ID = 7L;
    private static final long LISTING_PRICE_PT = 10_000L;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final FixtureRepository fixtureRepository = mock(FixtureRepository.class);
    private final ApiFootballFixtureProvider fixtureProvider = mock(ApiFootballFixtureProvider.class);
    private final MarketConfigService marketConfigService = mock(MarketConfigService.class);
    private BotContextFactory botContextFactory;
    private BotInputLifecycle lifecycle;
    private Fixture fixture;

    @BeforeEach
    void setUp() {
        // 진행 중이고 난이도 w가 동결된 토트넘(홈) 대 에버턴(원정) 경기
        fixture = Fixture.builder()
                .provider("API_FOOTBALL")
                .externalFixtureId(EXTERNAL_FIXTURE_ID)
                .externalCompetitionId(39L)
                .competition("Premier League")
                .homeExternalTeamId(TOTTENHAM_TEAM_ID)
                .homeTeam("Tottenham")
                .awayExternalTeamId(EVERTON_TEAM_ID)
                .awayTeam("Everton")
                .kickoffAt(NOW.minus(Duration.ofMinutes(70)))
                .status(FixtureStatus.LIVE)
                .build();
        ReflectionTestUtils.setField(fixture, "id", FIXTURE_ID);
        fixture.snapshotOdds(2_000L, 3_500L, 4_000L, 1_000L, 1_000L, "API_FOOTBALL", NOW.minus(Duration.ofHours(2)));
        when(fixtureRepository.findWithLockById(FIXTURE_ID)).thenReturn(Optional.of(fixture));
        when(fixtureRepository.save(any(Fixture.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(marketConfigService.getLong("live_polling_interval_millis")).thenReturn(300_000L);

        lifecycle = new BotInputLifecycle(mock(com.dfkef.footballstock.bot.repository.BotInputObservationRepository.class), Clock.fixed(NOW, ZoneOffset.UTC));
        botContextFactory = new BotContextFactory(
                mock(PlayerMatchEventRepository.class),
                mock(DividendPayoutRepository.class),
                mock(TradeRepository.class),
                mock(HoldingRepository.class),
                mock(WalletRepository.class),
                marketConfigService,
                new BotExpectationCalculator(),
                objectMapper,
                lifecycle,
                mock(com.dfkef.footballstock.bot.repository.BotOrderSignalRepository.class),
                mock(com.dfkef.footballstock.bot.repository.MomentumBotStateRepository.class),
                mock(com.dfkef.footballstock.bot.repository.PanicBotStateRepository.class),
                mock(com.dfkef.footballstock.bot.repository.BotInputObservationRepository.class),
                mock(com.dfkef.footballstock.market.repository.OrderRepository.class),
                mock(com.dfkef.footballstock.market.repository.PriceCandleRepository.class));
        lifecycle.initialize();
    }

    @Test
    @DisplayName("64분 Bergvall의 0분·0점은 평점 없이 소속 팀만 넣고, 66분의 2분·6.55점은 평점으로 넣는다")
    void bergvallZeroRatingIsExcludedThenPlayedRatingIsSupplied() {
        // Given / When: 64분 응답을 폴링한다.
        pollAt("64분.json", NOW);

        // Then: Bergvall은 평점 없이 토트넘 소속만 들어오고, 0점이 평점으로 들어가지 않는다.
        Map<RatingKey, RatingSnapshot> afterMinute64 = botContextFactory.loadTickSnapshot(List.of(), NOW).ratingMap();
        Optional<RatingSnapshot> bergvallAtMinute64 = afterMinute64.entrySet().stream()
                .filter(entry -> entry.getKey().externalPlayerId() == BERGVALL_EXTERNAL_ID)
                .map(Map.Entry::getValue)
                .findFirst();
        assertTrue(bergvallAtMinute64.isPresent());
        assertNull(bergvallAtMinute64.get().ratingMilli());
        assertEquals(TOTTENHAM_TEAM_ID, bergvallAtMinute64.get().externalTeamId());

        // When: 2분 뒤 66분 응답을 폴링한다.
        pollAt("66분.json", NOW.plus(Duration.ofMinutes(2)));

        // Then: Bergvall의 6.55가 토트넘 소속으로 들어온다.
        Map<RatingKey, RatingSnapshot> afterMinute66 = botContextFactory.loadTickSnapshot(List.of(), NOW).ratingMap();
        RatingSnapshot bergvallRating = afterMinute66.entrySet().stream()
                .filter(entry -> entry.getKey().externalPlayerId() == BERGVALL_EXTERNAL_ID)
                .map(Map.Entry::getValue)
                .filter(ratingSnapshot -> ratingSnapshot.ratingMilli() != null)
                .findFirst()
                .orElseThrow();
        assertEquals(6_550, bergvallRating.ratingMilli());
        assertEquals(TOTTENHAM_TEAM_ID, bergvallRating.externalTeamId());

        // Then: 봇은 틱마다 먼저 받은 장부터 한 장씩 읽으므로, 64분의 평점 없음 다음에 66분의 6.55를 본다.
        BotContext minute64Context = botContextFactory.create(
                bergvallBot(), tick(NOW.plus(Duration.ofMinutes(10)), List.of(), afterMinute66));
        BotContext minute66Context = botContextFactory.create(
                bergvallBot(), tick(NOW.plus(Duration.ofMinutes(10)).plusSeconds(5), List.of(), afterMinute66));
        assertNull(minute64Context.ratingMilli());
        assertEquals(6_550, minute66Context.ratingMilli());
    }

    @Test
    @DisplayName("0분·0점이라 평점이 빠진 Bergvall 봇도 같은 경기 상대 팀 골을 악재로 판단한다")
    void excludedRatingDoesNotDropFixtureTeamForOpponentGoal() {
        // Given: 64분 응답을 폴링했고, Bergvall은 0분·0점이라 평점에서 빠졌다.
        pollAt("64분.json", NOW);
        Map<RatingKey, RatingSnapshot> ratings = botContextFactory.loadTickSnapshot(List.of(), NOW).ratingMap();

        // And: 같은 경기에서 상대 팀 에버턴 선수의 골이 저장돼 봇 실행에 들어온다.
        EventSnapshot evertonGoal = new EventSnapshot(
                501L, FIXTURE_ID, null, EventType.GOAL, 999_001L, EVERTON_TEAM_ID,
                null, null, NOW.plusSeconds(10));

        // When: Bergvall 봇이 볼 수 있게 된 뒤 실행된다.
        BotContext context = botContextFactory.create(
                bergvallBot(), tick(NOW.plus(Duration.ofMinutes(10)), List.of(evertonGoal), ratings));

        // Then: 평점 제외 때문에 경기·팀 정보가 사라지지 않았다면, 상대 골을 악재로 보고 매도한다.
        assertEquals(List.of(OrderSide.SELL), new PanicStrategy().evaluate(context).newOrders().stream()
                .map(OrderIntent::side)
                .toList());
    }

    /** 저장된 응답 한 장을 외부 API 응답으로 돌려주고, 그 시각의 폴링 한 회차를 실제 경로로 돌린다. */
    private void pollAt(String fileName, Instant polledAt) {
        JsonNode item = read(fileName).path("response").path(0);
        FixtureSnapshot snapshot = new FixtureSnapshot(
                EXTERNAL_FIXTURE_ID,
                39L, "Premier League",
                TOTTENHAM_TEAM_ID, "Tottenham",
                EVERTON_TEAM_ID, "Everton",
                fixture.getKickoffAt(),
                FixtureStatus.LIVE,
                item.path("events"),
                item.path("players")
        );
        when(fixtureRepository.findPollingCandidates(
                "API_FOOTBALL", FixtureStatus.SCHEDULED, FixtureStatus.LIVE,
                polledAt.plus(Duration.ofMinutes(5))))
                .thenReturn(List.of(fixture));
        when(fixtureProvider.fetchByIds(List.of(EXTERNAL_FIXTURE_ID)))
                .thenReturn(Map.of(EXTERNAL_FIXTURE_ID, snapshot));

        LiveEventPollingScheduler scheduler = new LiveEventPollingScheduler(
                fixtureRepository,
                fixtureProvider,
                new ApiFootballMatchStatProvider(),
                mock(ApiFootballEventProvider.class),
                mock(EventIngestService.class),
                mock(StatIngestService.class),
                lifecycle,
                mock(APIbasedSyncService.class),
                mock(FeedAdminAlertService.class),
                mock(ApplicationEventPublisher.class),
                executingTransactionTemplate(),
                Clock.fixed(polledAt, ZoneOffset.UTC),
                marketConfigService
        );
        scheduler.initialize();
        scheduler.pollLiveFixtures();
    }

    private TransactionTemplate executingTransactionTemplate() {
        return new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(mock(TransactionStatus.class));
            }
        };
    }

    private TickSnapshot tick(Instant now, List<EventSnapshot> eventList, Map<RatingKey, RatingSnapshot> ratingMap) {
        return new TickSnapshot(
                now,
                Map.of(BOT_ID, new AssetSnapshot(408_000_000L, 40L)),
                Map.of(),
                Map.of(),
                Map.of(PLAYER_ID, LISTING_PRICE_PT),
                eventList,
                Map.of(),
                ratingMap,
                0
        );
    }

    private BotConfig bergvallBot() {
        BotConfig botConfig = mock(BotConfig.class);
        Player player = mock(Player.class);
        when(botConfig.getBotId()).thenReturn(BOT_ID);
        when(botConfig.getPlayer()).thenReturn(player);
        // 운영 봇 배치와 같은 공포봇 설정 — 이벤트 주문 비율을 운영 코드의 대체값에 기대지 않는다.
        when(botConfig.getParams()).thenReturn(
                "{\"dumpRate\":0.05,\"dumpPortion\":0.30,\"buyPortion\":0.05,\"recovery\":0.05,\"latencySec\":0}");
        when(player.getId()).thenReturn(PLAYER_ID);
        when(player.getExternalPlayerId()).thenReturn(BERGVALL_EXTERNAL_ID);
        when(player.getListingPrice()).thenReturn(LISTING_PRICE_PT);
        return botConfig;
    }

    private JsonNode read(String fileName) {
        try {
            return objectMapper.readTree(Files.readString(FIXTURE_DIRECTORY.resolve(fileName)));
        } catch (IOException exception) {
            throw new IllegalStateException("stored fixture snapshot read failed: " + fileName, exception);
        }
    }
}
