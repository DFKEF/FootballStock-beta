package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.PriceCandleRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.dto.PlayerDividendResponse;
import com.dfkef.footballstock.player.dto.PlayerResponse;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 선수(종목) 목록·상세와 경기별 배당 이력을 조회한다. */
@Service
public class PlayerService {

    private static final int RECENT_DIVIDEND_LIMIT = 10;

    private final PlayerRepository playerRepository;
    private final TradeRepository tradeRepository;
    private final PriceCandleRepository priceCandleRepository;
    private final DividendPayoutRepository dividendPayoutRepository;
    private final MarketConfigService marketConfigService;
    private final Clock clock;

    /** 선수와 최근 체결가만 사용하는 기본 조회 구성을 만든다. */
    PlayerService(PlayerRepository playerRepository, TradeRepository tradeRepository) {
        this(playerRepository, tradeRepository, null, null, null, Clock.systemUTC());
    }

    @Autowired
    public PlayerService(
            PlayerRepository playerRepository,
            TradeRepository tradeRepository,
            PriceCandleRepository priceCandleRepository,
            DividendPayoutRepository dividendPayoutRepository,
            MarketConfigService marketConfigService,
            Clock clock
    ) {
        this.playerRepository = playerRepository;
        this.tradeRepository = tradeRepository;
        this.priceCandleRepository = priceCandleRepository;
        this.dividendPayoutRepository = dividendPayoutRepository;
        this.marketConfigService = marketConfigService;
        this.clock = clock;
    }

    /**
     * 전 선수 목록을 조회한다.
     * 최근 체결가가 없으면 상장가를 현재가로 사용한다.
     *
     * @return 전 선수 목록
     */
    @Transactional(readOnly = true)
    public List<PlayerResponse> getPlayers() {
        return loadPlayerResponseList(playerRepository.findAll());
    }

    /**
     * 선수 목록에 선택 필터를 적용한 뒤 화면 지표로 정렬하고 페이지로 나눈다.
     * 대회 필터는 현재 소속팀이 아니라 정산된 경기의 대회 이력을 기준으로 한다.
     *
     * @param query 선수 이름 일부. null 또는 빈 문자열이면 전체
     * @param position 포지션. null 또는 빈 문자열이면 전체
     * @param competition 대회 이름. null 또는 빈 문자열이면 전체
     * @param team 현재 소속팀. null 또는 빈 문자열이면 전체
     * @param pageable 페이지와 정렬 조건
     * @return 필터와 정렬이 적용된 선수 페이지
     */
    @Transactional(readOnly = true)
    public Page<PlayerResponse> getPlayers(
            String query,
            String position,
            String competition,
            String team,
            Pageable pageable
    ) {
        List<Player> playerList = playerRepository.findForDiscovery(
                normalizeFilter(query),
                normalizeFilter(position),
                normalizeFilter(competition),
                normalizeFilter(team));
        Map<Long, Long> totalSharesMap = playerList.stream()
                .collect(Collectors.toMap(Player::getId, Player::getTotalShares));

        List<PlayerResponse> responseList = loadPlayerResponseList(playerList).stream()
                .sorted(playerComparator(pageable.getSort(), totalSharesMap))
                .toList();

        return page(responseList, pageable);
    }

    /**
     * 선수 상세를 조회한다.
     * 최근 체결가가 없으면 상장가를, 확정 일봉이 없으면 상장가를 전일 종가로 사용한다.
     *
     * @param playerId 조회할 선수 ID
     * @return 선수 상세
     */
    @Transactional(readOnly = true)
    public PlayerResponse getPlayer(long playerId) {
        Player player = playerRepository.findById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        long currentPrice = tradeRepository.findTopByPlayerIdOrderByIdDesc(playerId)
                .map(Trade::getPrice)
                .orElse(player.getListingPrice());
        long previousClosePrice = latestDailyCloseMap(List.of(playerId))
                .getOrDefault(playerId, player.getListingPrice());

        return PlayerResponse.toResponse(player, currentPrice, previousClosePrice);
    }

    /**
     * 선수의 경기별 확정 배당을 최근 10경기·이번 시즌·전체 범위로 조회한다.
     * 모든 범위는 경기 시작 시각이 최신인 순서로 반환한다.
     *
     * @param playerId 조회할 선수 ID
     * @param range 배당 이력 범위
     * @param pageable 페이지 조건
     * @return 경기별 확정 배당 페이지
     */
    @Transactional(readOnly = true)
    public Page<PlayerDividendResponse> getPlayerDividends(
            long playerId,
            DividendRange range,
            Pageable pageable
    ) {
        if (!playerRepository.existsById(playerId)) {
            throw new BusinessException(ErrorCode.PLAYER_NOT_FOUND);
        }

        List<DividendPayoutRepository.PlayerDividendHistory> historyList =
                dividendPayoutRepository.findPlayerDividendHistory(playerId);

        List<PlayerDividendResponse> responseList = switch (range) {
            case RECENT_10 -> historyList.stream()
                    .limit(RECENT_DIVIDEND_LIMIT)
                    .map(this::toDividendResponse)
                    .toList();
            case CURRENT_SEASON -> historyList.stream()
                    .filter(this::isCurrentSeason)
                    .map(this::toDividendResponse)
                    .toList();
            case ALL -> historyList.stream()
                    .map(this::toDividendResponse)
                    .toList();
        };

        return page(responseList, pageable);
    }

    private List<PlayerResponse> loadPlayerResponseList(List<Player> playerList) {
        // 조회 대상이 없으면 IN 절용 ID 목록도 만들지 않는다.
        if (playerList.isEmpty()) {
            return List.of();
        }

        List<Long> playerIdList = playerList.stream()
                .map(Player::getId)
                .toList();
        Map<Long, Long> latestTradePriceMap = tradeRepository
                .findLatestByPlayerIdIn(playerIdList).stream()
                .collect(Collectors.toMap(Trade::getPlayerId, Trade::getPrice));
        Map<Long, Long> previousClosePriceMap = latestDailyCloseMap(playerIdList);

        return playerList.stream()
                .map(player -> {
                    long currentPrice = latestTradePriceMap.getOrDefault(
                            player.getId(), player.getListingPrice());
                    long previousClosePrice = previousClosePriceMap.getOrDefault(
                            player.getId(), player.getListingPrice());
                    return PlayerResponse.toResponse(
                            player, currentPrice, previousClosePrice);
                })
                .toList();
    }

    private Map<Long, Long> latestDailyCloseMap(List<Long> playerIdList) {
        if (priceCandleRepository == null) {
            return Map.of();
        }

        return priceCandleRepository.findLatestDailyCloseByPlayerIdIn(playerIdList).stream()
                .collect(Collectors.toMap(
                        PriceCandleRepository.PreviousClose::getPlayerId,
                        PriceCandleRepository.PreviousClose::getClosePrice));
    }

    private Comparator<PlayerResponse> playerComparator(
            Sort sort,
            Map<Long, Long> totalSharesMap
    ) {
        Sort.Order order = sort.stream()
                .findFirst()
                .orElse(Sort.Order.asc("id"));

        Comparator<PlayerResponse> comparator = switch (order.getProperty()) {
            case "price" -> Comparator.comparingLong(PlayerResponse::lastPricePt);
            case "marketCap" -> Comparator.comparingLong(response -> Math.multiplyExact(
                    response.lastPricePt(), totalSharesMap.get(response.id())));
            case "changeRate" -> Comparator.comparingLong(PlayerResponse::changeRateBp);
            default -> Comparator.comparingLong(PlayerResponse::id);
        };
        if (order.isDescending()) {
            comparator = comparator.reversed();
        }

        return comparator.thenComparingLong(PlayerResponse::id);
    }

    private boolean isCurrentSeason(DividendPayoutRepository.PlayerDividendHistory history) {
        Instant seasonStart = seasonStart(history.getCompetition());
        return !history.getKickoffAt().isBefore(seasonStart);
    }

    private Instant seasonStart(String competition) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        return switch (marketConfigService.getText(competition)) {
            case "AUTUMN_SPRING" -> {
                int seasonStartYear = today.getMonthValue() >= 7
                        ? today.getYear()
                        : today.getYear() - 1;
                yield LocalDate.of(seasonStartYear, 7, 1)
                        .atStartOfDay(ZoneOffset.UTC)
                        .toInstant();
            }
            case "SPRING_AUTUMN" -> LocalDate.of(today.getYear(), 1, 1)
                    .atStartOfDay(ZoneOffset.UTC)
                    .toInstant();
            default -> throw new IllegalStateException(
                    "unsupported season cycle. competition=" + competition);
        };
    }

    private PlayerDividendResponse toDividendResponse(
            DividendPayoutRepository.PlayerDividendHistory history
    ) {
        return new PlayerDividendResponse(
                history.getFixtureId(),
                history.getCompetition(),
                history.getHomeTeam(),
                history.getAwayTeam(),
                history.getKickoffAt(),
                history.getStatScoreMilli(),
                history.getPerShareAmountUnit(),
                history.getSettledAt());
    }

    private String normalizeFilter(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private <T> Page<T> page(List<T> valueList, Pageable pageable) {
        if (pageable.isUnpaged()) {
            return new PageImpl<>(valueList);
        }

        int fromIndex = (int) Math.min(pageable.getOffset(), valueList.size());
        int toIndex = Math.min(fromIndex + pageable.getPageSize(), valueList.size());
        return new PageImpl<>(valueList.subList(fromIndex, toIndex), pageable, valueList.size());
    }

    /** 선수 경기별 배당 이력의 조회 범위. */
    public enum DividendRange {
        RECENT_10,
        CURRENT_SEASON,
        ALL
    }
}
