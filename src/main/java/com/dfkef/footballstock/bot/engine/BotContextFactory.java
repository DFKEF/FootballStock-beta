package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 봇의 틱 공통 데이터를 한 번 읽고, 반응 지연을 적용해 {@link BotContext}를 만든다 (D31). */
@Component
public class BotContextFactory {

    private static final int JITTER_RANGE_SECONDS = 120;

    private final PlayerMatchEventRepository eventRepository;
    private final TradeRepository tradeRepository;
    private final HoldingRepository holdingRepository;
    private final WalletRepository walletRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Instant startedAt;

    private final Map<Long, Set<Long>> seenEventIdSetMap = new ConcurrentHashMap<>();
    private final Map<RatingKey, RatingSnapshot> ratingMap = new ConcurrentHashMap<>();

    public BotContextFactory(
            PlayerMatchEventRepository eventRepository,
            TradeRepository tradeRepository,
            HoldingRepository holdingRepository,
            WalletRepository walletRepository,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.eventRepository = eventRepository;
        this.tradeRepository = tradeRepository;
        this.holdingRepository = holdingRepository;
        this.walletRepository = walletRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.startedAt = clock.instant();
    }

    /**
     * 한 틱에서 모든 봇이 공유할 지갑·재고·최근 체결가·활성 이벤트를 읽는다.
     * Repository 일괄 쿼리는 별도 단계이므로 현재는 기본 JPA 조회를 재사용한다.
     */
    @Transactional(readOnly = true)
    public TickSnapshot loadTickSnapshot(List<BotConfig> activeBotList) {
        // 틱 전체가 같은 기준 시각을 사용하도록 Clock을 한 번만 읽는다.
        Instant now = clock.instant();
        if (activeBotList == null || activeBotList.isEmpty()) {
            return new TickSnapshot(now, Map.of(), Map.of(), Map.of(), List.of(), Map.copyOf(ratingMap));
        }

        // 지갑과 담당 종목 재고를 한 번씩 읽는다.
        List<Long> botIdList = activeBotList.stream().map(BotConfig::getBotId).distinct().toList();
        List<Wallet> walletList = walletRepository.findAllById(botIdList);
        if (walletList.isEmpty() && botIdList.size() == 1) {
            walletList = walletRepository.findById(botIdList.getFirst()).stream().toList();
        }
        Map<Long, AssetSnapshot> walletMap = walletList.stream()
                .collect(Collectors.toMap(
                        Wallet::getMemberId,
                        wallet -> new AssetSnapshot(
                                Math.addExact(wallet.getBalance(), wallet.getLockedBalance()), 0L)
                ));

        List<Long> playerIdList = activeBotList.stream()
                .map(bot -> bot.getPlayer().getId())
                .distinct()
                .toList();
        Map<BotPlayerKey, Long> quantityMap = holdingRepository
                .findByMemberIdInAndPlayerIdIn(botIdList, playerIdList)
                .stream()
                .collect(Collectors.toMap(
                        holding -> new BotPlayerKey(holding.getMemberId(), holding.getPlayerId()),
                        holding -> Math.addExact(holding.getQuantity(), holding.getLockedQuantity())
                ));

        // Repository 변경 없이 전체 체결에서 선수별 최신 행만 남긴다.
        Set<Long> playerIdSet = new HashSet<>(playerIdList);
        Map<Long, Long> referencePriceMap = tradeRepository.findAll().stream()
                .filter(trade -> playerIdSet.contains(trade.getPlayerId()))
                .collect(Collectors.toMap(
                        Trade::getPlayerId,
                        Function.identity(),
                        (left, right) -> left.getId() > right.getId() ? left : right
                ))
                .entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().getPrice()));

        // supersede된 원본을 제외하고, 전략이 LAZY 연관관계를 만지지 않도록 값으로 평탄화한다.
        List<PlayerMatchEvent> eventList = eventRepository.findAll();
        Set<Long> supersededEventIdSet = eventList.stream()
                .map(PlayerMatchEvent::getSupersedesEvent)
                .filter(Objects::nonNull)
                .map(PlayerMatchEvent::getId)
                .collect(Collectors.toSet());
        List<EventSnapshot> activeEventList = eventList.stream()
                .filter(event -> !supersededEventIdSet.contains(event.getId()))
                .map(this::toEventSnapshot)
                .sorted(Comparator.comparing(EventSnapshot::receivedAt).thenComparing(EventSnapshot::eventId))
                .toList();

        // 취소 직후와 같은 가용 자산이 되도록 잠금분을 합친 봇별 자산 스냅샷을 완성한다.
        Map<Long, AssetSnapshot> assetMap = new HashMap<>();
        activeBotList.forEach(bot -> {
            AssetSnapshot wallet = walletMap.get(bot.getBotId());
            if (wallet == null) {
                wallet = walletRepository.findById(bot.getBotId())
                        .map(value -> new AssetSnapshot(
                                Math.addExact(value.getBalance(), value.getLockedBalance()), 0L))
                        .orElseThrow(() -> new IllegalStateException(
                                "wallet not found. memberId=" + bot.getBotId()));
            }
            long quantity = quantityMap.getOrDefault(
                    new BotPlayerKey(bot.getBotId(), bot.getPlayer().getId()), 0L);
            assetMap.put(bot.getBotId(), new AssetSnapshot(wallet.balanceUnit(), quantity));
        });

        // 봇별 create가 DB를 다시 읽지 않도록 이번 틱의 공유 입력을 불변 값으로 묶는다.
        return new TickSnapshot(
                now,
                Map.copyOf(assetMap),
                Map.copyOf(referencePriceMap),
                activeBotList.stream().collect(Collectors.toMap(
                        bot -> bot.getPlayer().getId(),
                        bot -> bot.getPlayer().getListingPrice(),
                        (first, second) -> first)),
                activeEventList,
                Map.copyOf(ratingMap)
        );
    }

    /** 공유 스냅샷에서 봇 하나가 이번 틱에 처음 볼 데이터만 조립한다. */
    public BotContext create(BotConfig botConfig, TickSnapshot snapshot) {
        // 담당 종목과 전략 파라미터에서 이 봇의 식별자·반응 지연을 확정한다.
        long botId = botConfig.getBotId();
        long playerId = botConfig.getPlayer().getId();
        Long externalPlayerId = botConfig.getPlayer().getExternalPlayerId();
        JsonNode params = objectMapper.readTree(botConfig.getParams());
        long latencySec = params.required("latencySec").asLong();

        // 공유 스냅샷에 이 봇의 취소 후 가용 자산이 반드시 포함되어야 한다.
        AssetSnapshot asset = snapshot.assetMap().get(botId);
        if (asset == null) {
            throw new IllegalStateException("bot asset snapshot not found. botId=" + botId);
        }

        // 담당 선수가 참가한 최신 경기의 팀·평점을 선택한다.
        Map.Entry<RatingKey, RatingSnapshot> currentRatingEntry = snapshot.ratingMap().entrySet().stream()
                .filter(entry -> Objects.equals(entry.getKey().externalPlayerId(), externalPlayerId))
                .max(Map.Entry.comparingByValue(Comparator.comparing(RatingSnapshot::receivedAt)))
                .orElse(null);
        Long currentFixtureId = currentRatingEntry == null ? null : currentRatingEntry.getKey().fixtureId();
        RatingSnapshot currentRating = currentRatingEntry == null ? null : currentRatingEntry.getValue();

        // 평점 공급 전에도 본인 이벤트가 있으면 그 경기 전체를 같은 컨텍스트에 포함한다.
        Set<Long> fixtureIdSet = new HashSet<>();
        if (currentFixtureId != null) {
            fixtureIdSet.add(currentFixtureId);
        }
        snapshot.activeEventList().stream()
                .filter(event -> Objects.equals(event.playerId(), playerId)
                        || Objects.equals(event.externalPlayerId(), externalPlayerId))
                .map(EventSnapshot::fixtureId)
                .filter(Objects::nonNull)
                .forEach(fixtureIdSet::add);

        // 봇 기동 또는 재활성화 이전 사건을 다시 반응하지 않도록 노출 하한을 정한다.
        Instant statusChangedAt = botConfig.getStatusChangedAt();
        Instant lowerBound = statusChangedAt != null && statusChangedAt.isAfter(startedAt)
                ? statusChangedAt : startedAt;
        Set<Long> seenEventIdSet = seenEventIdSetMap.computeIfAbsent(
                botId, ignored -> ConcurrentHashMap.newKeySet());

        // 관련 사건마다 반응 지연과 결정론적 지터를 적용해 이번 틱의 최초 노출만 모은다.
        List<BotVisibleEvent> visibleEventList = new ArrayList<>();
        for (EventSnapshot event : snapshot.activeEventList()) {
            boolean relevantNews = event.fixtureId() == null
                    && (Objects.equals(event.playerId(), playerId)
                    || Objects.equals(event.externalPlayerId(), externalPlayerId));
            boolean relevantFixtureEvent = event.fixtureId() != null && fixtureIdSet.contains(event.fixtureId());
            if (!relevantNews && !relevantFixtureEvent) {
                continue;
            }
            if (event.receivedAt().isBefore(lowerBound) || seenEventIdSet.contains(event.eventId())) {
                continue;
            }

            int jitterSec = Math.floorMod(Objects.hash(botId, event.eventId()), JITTER_RANGE_SECONDS);
            Instant visibleAt = event.receivedAt().plusSeconds(latencySec).plusSeconds(jitterSec);
            if (visibleAt.isAfter(snapshot.now())) {
                continue;
            }

            seenEventIdSet.add(event.eventId());
            visibleEventList.add(new BotVisibleEvent(
                    event.eventId(), event.eventType(), event.externalPlayerId(), event.externalTeamId(),
                    event.supersededEventType(), event.supersededExternalPlayerId()
            ));
        }

        // 최근 체결가가 없으면 상장가를 기준가로 사용해 전략 입력을 완성한다.
        long referencePricePt = snapshot.referencePriceMap().getOrDefault(
                playerId, snapshot.listingPriceMap().get(playerId));
        return new BotContext(
                botId,
                playerId,
                referencePricePt,
                asset.balanceUnit(),
                asset.quantity(),
                params,
                currentRating == null ? null : currentRating.externalTeamId(),
                currentRating == null ? null : currentRating.ratingMilli(),
                List.copyOf(visibleEventList)
        );
    }

    /** provider가 받은 최신 팀·평점을 재현 가능한 수신 시각과 함께 공급한다. */
    public void updateRating(
            long fixtureId,
            long externalPlayerId,
            Long externalTeamId,
            Integer ratingMilli,
            Instant receivedAt
    ) {
        RatingKey key = new RatingKey(fixtureId, externalPlayerId);
        ratingMap.compute(key, (ignored, previous) ->
                previous == null || !receivedAt.isBefore(previous.receivedAt())
                        ? new RatingSnapshot(externalTeamId, ratingMilli, receivedAt)
                        : previous);
    }

    /** 종료·무효 경기의 라이브 평점만 제거한다. */
    public void clearFixture(long fixtureId) {
        ratingMap.keySet().removeIf(key -> key.fixtureId() == fixtureId);
    }

    private EventSnapshot toEventSnapshot(PlayerMatchEvent event) {
        PlayerMatchEvent superseded = event.getSupersedesEvent();
        return new EventSnapshot(
                event.getId(),
                event.getFixture() == null ? null : event.getFixture().getId(),
                event.getPlayer() == null ? null : event.getPlayer().getId(),
                event.getEventType(),
                event.getExternalPlayerId(),
                event.getExternalTeamId(),
                superseded == null ? null : superseded.getEventType(),
                superseded == null ? null : superseded.getExternalPlayerId(),
                event.getReceivedAt()
        );
    }

    public record TickSnapshot(
            Instant now,
            Map<Long, AssetSnapshot> assetMap,
            Map<Long, Long> referencePriceMap,
            Map<Long, Long> listingPriceMap,
            List<EventSnapshot> activeEventList,
            Map<RatingKey, RatingSnapshot> ratingMap
    ) {
    }

    public record AssetSnapshot(long balanceUnit, long quantity) {
    }

    public record EventSnapshot(
            long eventId,
            Long fixtureId,
            Long playerId,
            EventType eventType,
            Long externalPlayerId,
            Long externalTeamId,
            EventType supersededEventType,
            Long supersededExternalPlayerId,
            Instant receivedAt
    ) {
    }

    public record RatingKey(long fixtureId, long externalPlayerId) {
    }

    public record RatingSnapshot(Long externalTeamId, Integer ratingMilli, Instant receivedAt) {
    }

    private record BotPlayerKey(long botId, long playerId) {
    }
}
