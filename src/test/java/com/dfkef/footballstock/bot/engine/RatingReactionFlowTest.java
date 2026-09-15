package com.dfkef.footballstock.bot.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.AssetSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.TickSnapshot;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.bot.strategy.BotExpectationCalculator;
import com.dfkef.footballstock.bot.strategy.PanicStrategy;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/**
 * 실제 {@link BotContextFactory}와 {@link PanicStrategy}를 이어서, 봇이 평점을 차례로 보고 내리는 판단을 검증한다.
 * <p>
 * 저장소는 봇 판단 밖의 경계라 mock으로 두고, 평점은 라이브 폴링이 부르는 {@code updateRating}으로만 넣는다.
 * 워터마크 값을 테스트가 직접 넣지 않으므로, Factory가 기억을 잘못 넘기면 여기서 드러난다.
 */
class RatingReactionFlowTest {

    private static final long BOT_ID = 44L;
    private static final long PLAYER_ID = 7L;
    private static final long EXTERNAL_PLAYER_ID = 306L;
    private static final long FIXTURE_ID = 900L;
    private static final long TEAM_ID = 50L;
    private static final long LISTING_PRICE_PT = 10_000L;
    private static final long BALANCE_UNIT = 408_000_000L;
    private static final long QUANTITY = 40L;
    private static final Instant STARTED_AT = Instant.parse("2026-08-10T00:00:00Z");

    /** 폴링 회차 사이 간격. */
    private static final Duration POLL_GAP = Duration.ofMinutes(5);

    /** 봇 실행 시각 — 수신 뒤 기본 대기 0초와 어떤 추가 대기보다도 늦게 잡아 매 회차 새 평점이 보이게 한다. */
    private static final Duration OBSERVE_AFTER = Duration.ofMinutes(4);

    private final Clock clock = mock(Clock.class);
    private final PanicStrategy strategy = new PanicStrategy();
    private BotContextFactory factory;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(STARTED_AT);
        factory = new BotContextFactory(
                mock(PlayerMatchEventRepository.class),
                mock(DividendPayoutRepository.class),
                mock(TradeRepository.class),
                mock(HoldingRepository.class),
                mock(WalletRepository.class),
                mock(MarketConfigService.class),
                new BotExpectationCalculator(),
                new ObjectMapper(),
                clock
        );
        factory.initialize();
    }

    @Test
    @DisplayName("같은 봇이 평점 6.8 → 7.8 → 6.8 → 6.0을 차례로 보면 관망 → 매수 → 관망 → 매도한다")
    void reactsToRatingSequenceThroughRealFactory() {
        // Given: 현금·주식이 충분하고 상충 이벤트 없이 평점만 회차마다 들어온다.

        // When / Then: 1인분 구간은 관망, 7.0 이상은 매수, 다시 1인분 구간은 관망, 6.5 미만은 매도
        assertEquals(List.of(), observeAndDecide(1, 6_800));
        assertEquals(List.of(OrderSide.BUY), observeAndDecide(2, 7_800));
        assertEquals(List.of(), observeAndDecide(3, 6_800));
        assertEquals(List.of(OrderSide.SELL), observeAndDecide(4, 6_000));
    }

    @Test
    @DisplayName("서버 기동 뒤 그 경기의 첫 유효 평점은 주문 없이 기준만 세우고, 다음 평점부터 반응한다")
    void firstValidRatingOnlySetsBaseline() {
        // Given: 이 봇은 이 경기 평점을 아직 본 적이 없다.

        // When: 첫 평점 7.8, 다음 평점 8.0
        List<OrderSide> firstDecision = observeAndDecide(1, 7_800);
        List<OrderSide> secondDecision = observeAndDecide(2, 8_000);

        // Then: 첫 평점은 기준만 세우고, 새로 오른 8.0에서 매수한다.
        assertEquals(List.of(), firstDecision);
        assertEquals(List.of(OrderSide.BUY), secondDecision);
    }

    @Test
    @DisplayName("평점 없음 회차는 첫 관측으로 치지 않아, 뒤이은 첫 유효 평점도 주문 없이 기준만 세운다")
    void missingRatingDoesNotTakeTheFirstObservation() {
        // Given: 첫 회차에는 평점이 비어 있었다.
        assertEquals(List.of(), observeAndDecide(1, null));

        // When: 처음으로 유효한 평점 7.8이 들어온다.
        List<OrderSide> firstValidDecision = observeAndDecide(2, 7_800);

        // Then: 평점 없음은 관측이 아니므로 7.8이 첫 관측이다 — 주문 없이 기준만 세운다.
        assertEquals(List.of(), firstValidDecision);
    }

    /**
     * 폴링 한 회차의 평점을 봇 메모리에 넣고, 볼 수 있게 된 뒤의 봇 실행에서 전략 판단 방향을 돌려준다.
     *
     * @param pollNumber 폴링 회차 번호 — 수신 시각과 평점 스냅샷 번호를 가른다
     * @param ratingMilli 이번 회차 평점 × 1,000. 평점이 없으면 {@code null}
     * @return 이번 봇 실행에서 전략이 만든 주문 방향 목록
     */
    private List<OrderSide> observeAndDecide(int pollNumber, Integer ratingMilli) {
        Instant receivedAt = STARTED_AT.plus(POLL_GAP.multipliedBy(pollNumber));
        factory.updateRating(FIXTURE_ID, EXTERNAL_PLAYER_ID, TEAM_ID, ratingMilli,
                "API_FOOTBALL|1208039|" + receivedAt.toEpochMilli(), receivedAt);

        // 봇 실행은 공통 스냅샷을 한 번 읽고, 이 봇의 자산과 함께 Context를 만든다.
        when(clock.instant()).thenReturn(receivedAt);
        TickSnapshot loaded = factory.loadTickSnapshot(List.of());
        TickSnapshot tick = new TickSnapshot(
                receivedAt.plus(OBSERVE_AFTER),
                Map.of(BOT_ID, new AssetSnapshot(BALANCE_UNIT, QUANTITY)),
                Map.of(),
                Map.of(),
                Map.of(PLAYER_ID, LISTING_PRICE_PT),
                List.of(),
                Map.of(),
                loaded.ratingMap(),
                0
        );
        BotContext context = factory.create(botConfig(), tick);

        return strategy.evaluate(context).stream()
                .map(OrderIntent::side)
                .toList();
    }

    private BotConfig botConfig() {
        BotConfig botConfig = mock(BotConfig.class);
        Player player = mock(Player.class);
        when(botConfig.getBotId()).thenReturn(BOT_ID);
        when(botConfig.getPlayer()).thenReturn(player);
        when(botConfig.getParams()).thenReturn("{\"latencySec\":0}");
        when(player.getId()).thenReturn(PLAYER_ID);
        when(player.getExternalPlayerId()).thenReturn(EXTERNAL_PLAYER_ID);
        when(player.getListingPrice()).thenReturn(LISTING_PRICE_PT);
        return botConfig;
    }
}
