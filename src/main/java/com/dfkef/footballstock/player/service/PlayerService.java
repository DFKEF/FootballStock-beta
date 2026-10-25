package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.PriceCandleRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.Team;
import com.dfkef.footballstock.player.domain.Competition;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.dto.PlayerDividendResponse;
import com.dfkef.footballstock.player.dto.PlayerResponse;
import com.dfkef.footballstock.player.dto.AdminPlayerResponse;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.repository.TeamRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.HashMap;
import java.util.Objects;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 선수(종목) 목록·상세와 경기별 배당 이력을 조회한다. 쓰기는 없다.
 * <p>
 * <b>호출하는 곳</b> — {@code PlayerController}, {@code AdminPlayerController}.
 * <p>
 * <b>지표를 만드는 재료</b> — 현재가 = 최근 체결가(없으면 상장가), 전일 종가 = 최근 확정 일봉 종가(없으면 상장가),
 * 배당 이력 = {@code dividend_payout}. 목록 정렬 기준(현재가·시총·등락률)이 DB 컬럼이 아닌 계산값이라,
 * 조건에 맞는 선수를 전부 읽어 메모리에서 정렬·페이지로 자른다.
 */
@Service
public class PlayerService {

    private static final int RECENT_DIVIDEND_LIMIT = 10;

    private final PlayerRepository playerRepository;
    private final TradeRepository tradeRepository;
    private final PriceCandleRepository priceCandleRepository;
    private final DividendPayoutRepository dividendPayoutRepository;
    private final FixtureRepository fixtureRepository;
    private final TeamRepository teamRepository;
    private final CompetitionRepository competitionRepository;
    private final MarketConfigService marketConfigService;
    private final Clock clock;

    /** 선수와 최근 체결가만 사용하는 기본 조회 구성을 만든다(같은 패키지의 테스트용). 봉·배당·설정 저장소 없이 만들며, 전일 종가는 상장가로 대신한다. */
    PlayerService(PlayerRepository playerRepository, TradeRepository tradeRepository) {
        this(playerRepository, tradeRepository, null, null, null, null, null, null, Clock.systemUTC());
    }

    @Autowired
    public PlayerService(
            PlayerRepository playerRepository,
            TradeRepository tradeRepository,
            PriceCandleRepository priceCandleRepository,
            DividendPayoutRepository dividendPayoutRepository,
            FixtureRepository fixtureRepository,
            TeamRepository teamRepository,
            CompetitionRepository competitionRepository,
            MarketConfigService marketConfigService,
            Clock clock
    ) {
        this.playerRepository = playerRepository;
        this.tradeRepository = tradeRepository;
        this.priceCandleRepository = priceCandleRepository;
        this.dividendPayoutRepository = dividendPayoutRepository;
        this.fixtureRepository = fixtureRepository;
        this.teamRepository = teamRepository;
        this.competitionRepository = competitionRepository;
        this.marketConfigService = marketConfigService;
        this.clock = clock;
    }

    /**
     * 전 선수 목록을 조회한다.
     * 최근 체결가가 없으면 상장가를 현재가로 사용한다.
     * <p>
     * 현재 운영 코드에서 호출하는 곳은 없다(테스트가 쓴다). API는 필터가 있는 {@link #getPlayers(String, String, String, String, Pageable)}를 쓴다.
     *
     * @return 전 선수 목록
     */
    @Transactional(readOnly = true)
    public List<PlayerResponse> getPlayers() {
        return loadPlayerResponseList(playerRepository.findAll());
    }

    /** 현재 소속팀에 리그가 확인된 상장·거래정지 선수의 리그 목록. DB 조회만 수행한다. 호출: {@code PlayerController.getLeagues}({@code GET /api/players/leagues}). */
    @Transactional(readOnly = true)
    public List<PlayerResponse.League> getLeagues() {
        return competitionRepository.findCurrentLeagues().stream()
                .map(competition -> new PlayerResponse.League(
                        competition.getApiFootballLeagueId(), competition.getName()))
                .toList();
    }

    /** 관리자 목록용 선수 기본 정보와 봇 강도를 조회한다. */
    @Transactional(readOnly = true)
    public List<AdminPlayerResponse.PlayerInfo> getAdminPlayerInfo() {
        List<Player> players = playerRepository.findAll(Sort.by("id"));
        Map<Long, PlayerResponse> responseById = loadPlayerResponseList(players).stream()
                .collect(Collectors.toMap(PlayerResponse::id, response -> response));

        return players.stream()
                .map(player -> new AdminPlayerResponse.PlayerInfo(
                        responseById.get(player.getId()),
                        player.getExternalPlayerId(),
                        player.getBotIntensity().name()))
                .toList();
    }

    /**
     * 선수 목록에 선택 필터를 적용한 뒤 화면 지표로 정렬하고 페이지로 나눈다.
     * 대회 필터는 현재 소속팀이 아니라 정산된 경기의 대회 이력을 기준으로 한다.
     * <p>
     * <b>호출하는 곳</b> — {@code PlayerController.getPlayers}({@code GET /api/players}).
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
     * <p>
     * <b>호출하는 곳</b> — {@code PlayerController.getPlayer}({@code GET /api/players/{id}}).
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

        String teamLogoUrl = teamLogoUrlMap(List.of(player)).get(playerId);
        PlayerResponse.League league = currentLeagueMap(List.of(player)).get(playerId);
        return PlayerResponse.toResponse(player, currentPrice, previousClosePrice, teamLogoUrl, league);
    }

    /**
     * 선수의 현재 시각 이후 SCHEDULED 경기 중 가장 가까운 한 건을 조회한다.
     * <p>
     * 경기는 배당 명단({@code FixtureListedPlayer})에 이 선수가 연결된 것만 보며, 상대 팀은 명단의 홈·원정으로 가린다.
     * <b>호출하는 곳</b> — {@code PlayerController.getNextFixture}({@code GET /api/players/{id}/next-fixture}).
     *
     * @param playerId 선수 ID
     * @return 대회·홈원정·상대 팀·킥오프 시각
     * @throws BusinessException 선수가 없으면 {@code PLAYER_NOT_FOUND}, 예정 경기가 없으면 {@code FIXTURE_NOT_FOUND}
     */
    @Transactional(readOnly = true)
    public PlayerResponse.NextFixture getNextFixture(long playerId) {
        if (!playerRepository.existsById(playerId)) {
            throw new BusinessException(ErrorCode.PLAYER_NOT_FOUND);
        }

        FixtureRepository.NextFixtureRow fixture = fixtureRepository
                .findNextFixtures(
                        playerId,
                        FixtureStatus.SCHEDULED,
                        clock.instant(),
                        PageRequest.of(0, 1))
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));
        Fixture fixtureInfo = fixture.getFixture();
        MatchSide side = fixture.getSide();
        String opponentTeam = side == MatchSide.HOME
                ? fixtureInfo.getAwayTeam()
                : fixtureInfo.getHomeTeam();

        return new PlayerResponse.NextFixture(
                fixtureInfo.getCompetition(),
                side.name(),
                opponentTeam,
                fixtureInfo.getKickoffAt());
    }

    /**
     * 선수의 경기별 가계산·보류·취소·확정 결과를 최근 10경기·이번 시즌·전체 범위로 조회한다.
     * 모든 범위는 경기 시작 시각이 최신인 순서로 반환한다.
     * <p>
     * {@code CURRENT_SEASON}은 대회마다 시즌 시작일이 달라 {@link #seasonStart}로 경기마다 판정한다.
     * <b>호출하는 곳</b> — {@code PlayerController.getPlayerDividends}({@code GET /api/players/{id}/dividend}).
     *
     * @param playerId 조회할 선수 ID
     * @param range 배당 이력 범위
     * @param pageable 페이지 조건
     * @return 경기별 저장된 배당 결과 페이지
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

    /** 선수 경기별 배당 이력의 조회 범위: {@code RECENT_10}=최근 10경기, {@code CURRENT_SEASON}=대회별 이번 시즌, {@code ALL}=전체. */
    public enum DividendRange {
        RECENT_10,
        CURRENT_SEASON,
        ALL
    }

    /*
        PRIVATE
     */

    /**
     * 외부 팀 번호로 현재 리그를 일괄 조회해 선수별 응답 자료를 만든다.
     * 이름만 같은 팀이나 과거 경기 대회를 소속 리그로 대신하지 않는다.
     * <p>테스트용 생성자처럼 저장소가 없거나, 팀·리그가 확인되지 않은 선수는 Map에 넣지 않는다(응답에서 {@code null}).
     * 호출: {@link #getPlayer}(단건), {@code loadPlayerResponseList}(목록).
     */
    private Map<Long, PlayerResponse.League> currentLeagueMap(List<Player> playerList) {
        if (teamRepository == null || competitionRepository == null || playerList.isEmpty()) {
            return Map.of();
        }

        // 현재 소속팀과 그 팀의 확인된 리그 번호를 한 번에 읽는다.
        List<Long> teamIdList = playerList.stream()
                .map(Player::getExternalTeamId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (teamIdList.isEmpty()) {
            return Map.of();
        }
        Map<Long, Long> leagueIdByTeam = teamRepository.findAllById(teamIdList).stream()
                .filter(team -> team.getCurrentLeagueId() != null)
                .collect(Collectors.toMap(Team::getApiFootballTeamId, Team::getCurrentLeagueId));
        List<Long> leagueIdList = leagueIdByTeam.values().stream().distinct().toList();
        if (leagueIdList.isEmpty()) {
            return Map.of();
        }

        // 대회 이름은 카탈로그에서 읽어 번호와 함께 반환한다.
        Map<Long, PlayerResponse.League> leagueById = competitionRepository.findAllById(leagueIdList).stream()
                .collect(Collectors.toMap(Competition::getApiFootballLeagueId,
                        competition -> new PlayerResponse.League(
                                competition.getApiFootballLeagueId(), competition.getName())));

        // 선수 → 팀 → 리그 순으로 이어 붙인다.
        Map<Long, PlayerResponse.League> leagueByPlayer = new HashMap<>();
        for (Player player : playerList) {
            PlayerResponse.League league = leagueById.get(leagueIdByTeam.get(player.getExternalTeamId()));
            if (league != null) {
                leagueByPlayer.put(player.getId(), league);
            }
        }

        return leagueByPlayer;
    }

    /** 선수 목록의 현재가·전일 종가를 IN 조회 두 번으로 한꺼번에 읽어 응답 목록을 만든다(선수마다 조회하지 않는다). */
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
        Map<Long, String> teamLogoUrlMap = teamLogoUrlMap(playerList);
        Map<Long, PlayerResponse.League> currentLeagueMap = currentLeagueMap(playerList);

        return playerList.stream()
                .map(player -> {
                    long currentPrice = latestTradePriceMap.getOrDefault(
                            player.getId(), player.getListingPrice());
                    long previousClosePrice = previousClosePriceMap.getOrDefault(
                            player.getId(), player.getListingPrice());
                    return PlayerResponse.toResponse(
                            player, currentPrice, previousClosePrice,
                            teamLogoUrlMap.get(player.getId()), currentLeagueMap.get(player.getId()));
                })
                .toList();
    }

    /**
     * 선수 ID → 현재 팀 로고 URL. 외부 팀 번호를 우선하고, 번호 확정 전에는 정확히 같은 팀 이름으로 찾는다.
     * <p>
     * 로고를 찾지 못한 선수는 Map에 넣지 않는다(응답에서 {@code null}). 두 인자 보조 생성자처럼 팀 저장소가 없으면 빈 Map이다.
     * <b>호출하는 곳</b> — 선수 단건 조회와 목록 조회({@code PlayerResponse} 변환 직전).
     * <b>흐름</b>
     * <ol>
     *   <li>외부 팀 번호로 팀 카탈로그를 한 번에 찾는다.</li>
     *   <li>번호가 없거나 번호로 로고를 못 찾은 선수의 팀 이름만 모아 이름으로 한 번 더 찾는다.</li>
     *   <li>선수마다 번호 결과 → 이름 결과 순으로 로고를 고른다.</li>
     * </ol>
     */
    private Map<Long, String> teamLogoUrlMap(List<Player> playerList) {
        if (teamRepository == null) {
            return Map.of();
        }

        List<Long> teamIdList = playerList.stream()
                .map(Player::getExternalTeamId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, String> logoUrlByTeamId = (teamIdList.isEmpty()
                ? List.<Team>of()
                : teamRepository.findAllById(teamIdList)).stream()
                .filter(team -> team.getLogoImgUrl() != null)
                .collect(Collectors.toMap(
                        team -> team.getApiFootballTeamId(),
                        team -> team.getLogoImgUrl()));

        List<String> unresolvedTeamNameList = playerList.stream()
                .filter(player -> player.getExternalTeamId() == null
                        || !logoUrlByTeamId.containsKey(player.getExternalTeamId()))
                .map(Player::getTeam)
                .filter(teamName -> teamName != null && !teamName.isBlank())
                .distinct()
                .toList();
        Map<String, String> logoUrlByTeamName = (unresolvedTeamNameList.isEmpty()
                ? List.<Team>of()
                : teamRepository.findAllByNameIn(unresolvedTeamNameList)).stream()
                .filter(team -> team.getLogoImgUrl() != null)
                // 같은 이름의 팀이 여럿이면 먼저 읽힌 쪽을 쓴다.
                .collect(Collectors.toMap(
                        team -> team.getName(),
                        team -> team.getLogoImgUrl(),
                        (first, ignored) -> first));

        Map<Long, String> logoUrlByPlayerId = new java.util.LinkedHashMap<>();
        playerList.forEach(player -> {
            String logoUrl = player.getExternalTeamId() == null
                    ? null
                    : logoUrlByTeamId.get(player.getExternalTeamId());
            if (logoUrl == null) {
                logoUrl = logoUrlByTeamName.get(player.getTeam());
            }
            if (logoUrl != null) {
                logoUrlByPlayerId.put(player.getId(), logoUrl);
            }
        });
        return Map.copyOf(logoUrlByPlayerId);
    }

    /** 선수 ID → 가장 최근 확정 일봉 종가(pt). 봉 저장소 없이 만든 테스트 구성이면 빈 Map. */
    private Map<Long, Long> latestDailyCloseMap(List<Long> playerIdList) {
        if (priceCandleRepository == null) {
            return Map.of();
        }

        return priceCandleRepository.findLatestDailyCloseByPlayerIdIn(playerIdList).stream()
                .collect(Collectors.toMap(
                        PriceCandleRepository.PreviousClose::getPlayerId,
                        PriceCandleRepository.PreviousClose::getClosePrice));
    }

    /**
     * 요청 정렬의 첫 항목으로 비교기를 만든다. 지원 속성: {@code price}, {@code marketCap}, {@code changeRate}, 그 밖은 {@code id}.
     * 값이 같으면 ID 오름차순으로 순서를 고정한다. 시총은 현재가 × 발행량으로 비교한다.
     */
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

    /** 이 배당 이력 경기가 그 대회의 이번 시즌 시작일 이후에 열렸는지. */
    private boolean isCurrentSeason(DividendPayoutRepository.PlayerDividendHistory history) {
        Instant seasonStart = seasonStart(history.getCompetition());
        return !history.getKickoffAt().isBefore(seasonStart);
    }

    /**
     * 대회의 이번 시즌 시작 시각(UTC).
     * <p>
     * {@code market_config}에 대회 이름을 키로 시즌 주기가 들어 있다: {@code AUTUMN_SPRING}(유럽식, 7월 1일 시작 — 1~6월이면 작년 7월 1일),
     * {@code SPRING_AUTUMN}(춘추제, 1월 1일 시작). 그 밖의 값이면 실패.
     */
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

    /** 배당 이력 조회 결과 한 행을 API 응답으로 옮긴다. */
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
                history.getSettledAt(),
                history.getMinutes(),
                history.getGoals(),
                history.getAssists(),
                history.getRedCards(),
                history.getRatingMilli(),
                FixtureStatus.valueOf(history.getFixtureStatus()));
    }

    /** 빈 문자열 필터는 {@code null}(조건 끔)로 바꾸고, 값이 있으면 앞뒤 공백을 뗀다. */
    private String normalizeFilter(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** 메모리 목록을 요청한 페이지만큼 잘라 {@link Page}로 감싼다. 페이지 요청이 없으면 전체를 한 페이지로. */
    private <T> Page<T> page(List<T> valueList, Pageable pageable) {
        if (pageable.isUnpaged()) {
            return new PageImpl<>(valueList);
        }

        int fromIndex = (int) Math.min(pageable.getOffset(), valueList.size());
        int toIndex = Math.min(fromIndex + pageable.getPageSize(), valueList.size());
        return new PageImpl<>(valueList.subList(fromIndex, toIndex), pageable, valueList.size());
    }
}
