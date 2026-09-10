package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.bot.service.BotProvisioningService;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.domain.Es0SeasonInputSnapshot;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.domain.Team;
import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.dto.SeasonAdjustedScoreSummary;
import com.dfkef.footballstock.player.provider.ListingDataProvider;
import com.dfkef.footballstock.player.provider.PlayerSeasonStatsProvider;
import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.PlayerListingInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import com.dfkef.footballstock.player.repository.Es0SeasonInputSnapshotRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.repository.TeamRepository;
import jakarta.validation.constraints.Positive;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 선수 상장(IPO)과 봇 강도 조절을 담당한다. */
@Service
@RequiredArgsConstructor
@Slf4j
public class ListingService {

    private final PlayerRepository playerRepository;
    private final OrderService orderService;
    private final TeamRepository teamRepository;
    private final CompetitionClassificationRepository classificationRepository;
    private final LeagueStrengthSnapshotRepository leagueStrengthSnapshotRepository;
    private final Es0SeasonInputSnapshotRepository es0SeasonInputSnapshotRepository;

    private final MarketConfigService marketConfigService;
    private final AccountTransactionService accountTransactionService;
    private final BotProvisioningService botProvisioningService;

    private final StatScoreCalculator statScoreCalculator;
    private final HistoricalScoreNormalizer historicalScoreNormalizer;
    private final Es0Calculator es0Calculator;
    private final Clock clock;

    private final String strengthSource = "OPTA";

    /**
     * 선수를 상장한다 (IPO, §3.2) — 하나의 {@code @Transactional}로 계산과 저장을 조립한다.
     * <p>
     * 최근 2시즌의 <b>공식 클럽 경기</b>로 {@code E[S]₀}를 산정하고, 상장가·발행량·배당 단가
     * {@code D}를 함께 확정한다. {@code E[S]₀}와 {@code D}는 이 시점에 한 번 계산해
     * <b>영구 동결</b>한다 (D3/D11).
     * <p>
     * 실행 단계별 흐름은 {@code System Structure.md}의 상장 흐름에 한 곳으로 정리돼 있다.
     * 여기에는 실패 조건과 순서 계약만 남긴다.
     * <p>
     * <b>반드시 이 순서로 걸러야 한다:</b>
     * <ol>
     *   <li>{@link ListingDataProvider#fetchTeam}의 {@code national}이 참인 조각 제외
     *   <li>{@code competition_classification}이 {@code EXCLUDED_FROM_ES0}인 조각 제외
     *   <li>남은 <b>포함 대회</b>에서만 평점 결측을 검사
     * </ol>
     * 순서가 뒤집히면 제외될 조각의 결측이 상장을 막는다 (케인 프리시즌 조각).
     * 제외 분류는 <b>분자와 분모 양쪽에</b> 같이 적용한다.
     * <p>
     * <b>상장을 실패시키는 조건:</b>
     * <ul>
     *   <li>클럽 대회인데 {@code competition_classification}에 행이 없다 — 미분류를
     *       조용히 버리면 공식전 누락을 통과시킨다
     *   <li>포함 대회에 출전 기록이 있는데 평균 평점이 없다
     *   <li>최신 리그 강도 묶음에 그 리그 행이 없다 — 1.0으로 추측하지 않는다 (D41)
     *   <li>포함 대회 출전 조각의 {@code teamId}가 이적 기록에서 유도한 소속팀 집합에
     *       포함되지 않는다 — 분모가 조용히 틀릴 수 있다
     * </ul>
     * <p>
     * <b>분모 {@code teamGames}:</b> 팀의 시즌 전체 경기 수가 아니라 <b>소속 구간</b>의
     * 포함 대회 공식 경기 수다. 시즌 중 이적하면 구간별로 세어 합산한다. 이적 당일 경기는
     * <b>새 팀({@code teams.in})에 귀속</b>한다 — 케인이 이적일 슈퍼컵에 실제로 출전했다.
     * 이적 기록이 아예 없으면 포함 대회 조각의 {@code teamId}가 하나일 때만 전 시즌 소속으로
     * 간주한다. {@link ListingDataProvider#fetchTeamSeasonFixtures} 응답은 DB에 저장하지 않고
     * 메모리에서 걸러 쓴다.
     * <p>
     * <b>리그 강도:</b> 소스는 {@code "OPTA"}다 — 선수 스탯 provider 키
     * ({@code "API_FOOTBALL"})를 스냅샷 source로 쓰면 안 된다. 조회는 반드시
     * 묶음 먼저·리그 나중 2단계다. 국내 컵의 {@code leagueMultiplierMilli}는 같은
     * {@code teamId}·시즌 조각 중 {@code DOMESTIC_LEAGUE}로 분류된 조각의
     * {@code leagueId}로 조회한 값을 쓴다. 대회 factor는
     * {@code marketConfigService.getLong(competitionType.name())}으로 읽는다.
     * <p>
     * 마지막으로 시즌별 계산 입력을 {@code es0_season_input}에 한 행씩 남긴다 (D46) —
     * 동결된 값의 근거를 나중에 재검산하기 위한 영수증이다.
     * <p>
     * 주식·현금 발행 기록은 <b>출처가 다르다</b>: 주식은 {@code SHARE_ISSUER → TREASURY}
     * 전량 후 {@code TREASURY → 시장조성 봇} 30%({@code reason=IPO_ALLOC}), 현금은
     * {@code LIQUIDITY_POOL → 시장조성 봇}({@code reason=MM_FUNDING})이다. 국고에서
     * 현금을 빼면 국고 잔고가 "매도 대금 − 지원액"으로 뭉개져 통화 지표가 안 보인다 (D44).
     *
     * @param request 상장할 선수 표시 정보와 몸값
     * @param playerSeasonStatsProvider 시즌별 선수 통계 공급자
     * @param listingDataProvider 팀·이적·경기·시즌 기간 공급자
     * @return 생성된 선수 ID
     */
    @Transactional
    public long listPlayer(
            ListingRequest request,
            PlayerSeasonStatsProvider playerSeasonStatsProvider,
            ListingDataProvider listingDataProvider
    ) {
        long playerId = request.externalPlayerId();

        // 중복 상장은 외부 데이터 조회와 자산 변동 전에 막는다.
        if (playerRepository.existsByExternalPlayerId(playerId)) {
            throw new BusinessException(ErrorCode.DUPLICATE_LISTING);
        }

        /*
             기준 시즌은 7월 1일 컷오프로 정하고, 실제 시즌은 그 선수가 뛴 시즌 목록에서 고른다.
             추춘제(5월 종료)든 춘추제(12월 종료)든 이 시점엔 이미 끝나 있어서
             진행 중인 시즌의 미완성 분모가 동결되는 일이 없다. 챔스 결승이 6월 초로 밀리는 해도 안전하다.

             대가: 1~6월에 춘추제 리그(브라질·MLS 등) 선수를 상장하면 작년 12월에 끝난 시즌 대신
             그 전 시즌을 쓴다. 틀린 값이 아니라 묵은 값이라 감수한다.
             좁히려면 competition.season_cycle을 보고 컷오프를 리그별로 가르면 된다.
         */

        LocalDate today = LocalDate.now(clock);
        int baseSeason = today.getMonthValue() >= 7 ? today.getYear() - 1 : today.getYear() - 2;

        // 시즌에 구멍이 있으면(부상·무적 등) 그 아래 시즌을 당겨쓴다.
        // E[S]₀의 70:30은 "연도"가 아니라 "뛴 시즌 중 최신 둘"에 걸린다
        List<Integer> prevSeasons = playerSeasonStatsProvider.fetchSeasons(playerId).stream()
                .filter(season -> season <= baseSeason)
                .sorted(Comparator.reverseOrder())
                .limit(2)
                .sorted()
                .toList();

        if (prevSeasons.size() < 2) {
            throw new IllegalStateException(
                    "player does not have two seasons before " + baseSeason + ". playerId=" + playerId);
        }

        // 시즌 및 대회별 스텟 Fetch,
        Map<Integer, List<SeasonCompetitionStats>> seasonStatsListMap =
                prevSeasons.parallelStream()
                        .collect(Collectors.toMap(
                                seasonYear -> seasonYear,
                                seasonYear -> playerSeasonStatsProvider.fetchSeasonStats(playerId, seasonYear)
                        ));


        // 리그 강도 묶음은 상장 1회당 한 번만 고정한다 — 리그마다 다시 찾으면 묶음이 섞인다
        LocalDate strengthAsOfDate = leagueStrengthSnapshotRepository
                .findLatestSourceAsOfDate(strengthSource)
                .orElseThrow(() -> new IllegalStateException(
                        "league strength snapshot not found. source=" + strengthSource));

        // 시즌별 보정 점수 합계와 소속 팀 경기 수를 최신 시즌 순으로 준비한다.
        List<SeasonAdjustedScoreSummary> adjustedStatScores =
                calculateSeasonAdjustedScores(
                        playerId, prevSeasons, seasonStatsListMap, strengthAsOfDate,
                        listingDataProvider);

        // E[S]₀ 최종 계산
        SeasonAdjustedScoreSummary prevSeason = adjustedStatScores.getFirst();
        SeasonAdjustedScoreSummary prevPrevSeason = adjustedStatScores.getLast();
        long es0_value = es0Calculator.calculateMilli(prevSeason.adjustedScoreSumMilli(), prevSeason.teamGames(),
                                                      prevPrevSeason.adjustedScoreSumMilli(), prevPrevSeason.teamGames());

        // 상장가, 발행량, 배당 단가 설정
        long playerMarketValue = request.marketValueEurM();
        long listingPrice = playerMarketValue * 100;
        long totalShares = marketConfigService.getLong("total_shares_value");
        long D = Math.floorDiv(
                Math.multiplyExact(listingPrice, 2_000L),
                es0_value
        );

        // E[S]₀와 D는 여기서 한 번 고정하고 이후 갱신하지 않는다 (D3/D11)
        Player player = playerRepository.save(Player.builder()
                .externalPlayerId(playerId)
                .name(request.name())
                .photoUrl(request.photoUrl())
                .team(request.team())
                .position(request.position())
                .marketValueEurM(request.marketValueEurM())
                .listingPrice(listingPrice)
                .totalShares(totalShares)
                .es0BaselineMilli(es0_value)
                .dividendUnit(D)
                .botIntensity(BotIntensity.HIGH)
                .status(PlayerStatus.LISTED)
                .listedAt(clock.instant())
                .build());

        // 주식 발행: SHARE_ISSUER -> TREASURY 전량
        accountTransactionService.record(null, List.of(
                new EntryLine(
                        TransactionReason.SHARE_ISSUE, AccountType.SHARE_ISSUER,
                        null, player, 0L, -totalShares),
                new EntryLine(
                        TransactionReason.SHARE_ISSUE, AccountType.TREASURY,
                        null, player, 0L, totalShares)));

        // 상장 직후 시장조성 봇의 주식과 운영 현금을 같은 트랜잭션으로 배정한다.
        botProvisioningService.provision(player);

        // 동결된 값의 근거를 남긴다 (D46)
        es0SeasonInputSnapshotRepository.saveAll(adjustedStatScores.stream()
                .map(summary -> Es0SeasonInputSnapshot.builder()
                        .playerId(player.getId())
                        .seasonYear(summary.seasonYear())
                        .adjustedScoreSumMilli(summary.adjustedScoreSumMilli())
                        .teamGames(summary.teamGames())
                        .statsProvider(playerSeasonStatsProvider.providerKey())
                        .strengthSource(strengthSource)
                        .strengthSourceAsOfDate(strengthAsOfDate)
                        .build())
                .toList());

        log.info("Player listing completed. playerId={}, externalPlayerId={}, listingPrice={}",
                player.getId(), request.externalPlayerId(), listingPrice);
        return player.getId();
    }

    /**
     * 선수의 봇 강도를 변경한다 (D10).
     * <p>
     * TODO 3단계: 구현.
     *
     * @param playerId  대상 선수 ID
     * @param intensity {@code HIGH}/{@code LOW}/{@code OFF} 중 하나
     */
    @Transactional
    public void changeBotIntensity(long playerId, String intensity) {
        BotIntensity targetIntensity;
        try {
            targetIntensity = BotIntensity.valueOf(intensity);
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new BusinessException(ErrorCode.INVALID_BOT_INTENSITY);
        }

        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        BotIntensity previousIntensity = player.getBotIntensity();
        player.changeBotIntensity(targetIntensity);

        if (targetIntensity == BotIntensity.OFF
                || (previousIntensity == BotIntensity.HIGH && targetIntensity == BotIntensity.LOW)) {
            orderService.cancelActiveBotOrders(playerId);
        }
        log.info("Bot intensity changed. playerId={}, previousIntensity={}, targetIntensity={}",
                playerId, previousIntensity, targetIntensity);
    }

    /**
     * API-Football 선수 정보를 상장 확인용 요청으로 만든다.
     * <p>
     * 이름·사진·최근 시즌의 팀·포지션은 API 응답에서 채우고, 몸값은 관리자가 입력한 값을
     * 사용한다. 관리자가 선수 정보를 확인한 뒤 같은 {@link ListingRequest}를
     * {@link #listPlayer(ListingRequest, PlayerSeasonStatsProvider, ListingDataProvider)}에 전달한다.
     *
     * @param externalPlayerId API-Football {@code player.id}
     * @param marketValueEurM 관리자 입력 몸값(백만 유로 단위)
     * @param listingDataProvider 선수 표시 정보 공급자
     * @return 관리자 확인 화면에 표시할 상장 요청
     */
    @Transactional(readOnly = true)
    public ListingRequest getListingRequest(
            @Positive long externalPlayerId,
            @Positive int marketValueEurM,
            ListingDataProvider listingDataProvider
    ) {

        // api에서 관리자가 알아온 playerId로 GET요청 날려서 받아와야함
        PlayerListingInfo playerInfo =
                listingDataProvider.fetchPlayerListingInfo(externalPlayerId);

        return new ListingRequest(
                playerInfo.externalPlayerId(),
                playerInfo.name(),
                playerInfo.photoUrl(),
                playerInfo.team(),
                playerInfo.position(),
                marketValueEurM);
    }
    
    /**
     * E[S]₀ 계산에 사용할 시즌별 보정 점수 합계와 소속 팀 경기 수를 준비한다.
     *
     * <ol>
     *   <li>포함 대회 기록을 골라 점수와 경기 수 계산에 같은 목록을 사용한다.</li>
     *   <li>시즌별 보정 점수 합계를 계산한다.</li>
     *   <li>시즌별 소속 구간의 팀 경기 수를 계산한다.</li>
     *   <li>두 값을 묶어 최신 시즌부터 반환한다.</li>
     * </ol>
     *
     * <p>대회 분류와 리그 강도 조회, 팀 저장이 포함되므로 호출한 상장 트랜잭션에서
     * 순차 실행한다. 리그 강도 기준일은 호출 전에 한 번 고정한 값을 사용한다.</p>
     *
     * @param playerId API-Football 선수 ID
     * @param prevSeasons 상장 계산 대상으로 선택한 두 시즌
     * @param seasonStatsListMap 시즌별로 조회한 대회 기록
     * @param strengthAsOfDate 이번 상장에 사용할 리그 강도 묶음의 기준일
     * @param listingDataProvider 팀·이적·경기·시즌 기간 공급자
     * @return 최신 시즌이 앞에 오는 시즌별 계산 결과
     */
    private List<SeasonAdjustedScoreSummary> calculateSeasonAdjustedScores(
            long playerId,
            List<Integer> prevSeasons,
            Map<Integer, List<SeasonCompetitionStats>> seasonStatsListMap,
            LocalDate strengthAsOfDate,
            ListingDataProvider listingDataProvider
    ) {
        // 조각 필터는 한 번만 돌리고 분자와 분모가 같은 목록을 쓴다
        Map<Integer, List<SeasonCompetitionStats>> includedStatsMap =
                prevSeasons.stream()
                        .collect(Collectors.toMap(
                                seasonYear -> seasonYear,
                                seasonYear -> includedStats(
                                        seasonStatsListMap.get(seasonYear), listingDataProvider)
                        ));

        // 분자 구하기
        Map<Integer, Long> adjustedScoreSumMilliMap = prevSeasons.stream()
                .collect(Collectors.toMap(
                        seasonYear -> seasonYear,
                        seasonYear -> adjustedScoreSumMilli(
                                includedStatsMap.get(seasonYear), strengthAsOfDate)
                ));

        // 분모 구하기
        Map<Integer, Integer> teamGamesMap = prevSeasons.stream()
                .collect(Collectors.toMap(
                        seasonYear -> seasonYear,
                        seasonYear -> teamGames(
                                playerId, seasonYear, includedStatsMap.get(seasonYear),
                                listingDataProvider)
                ));

        // 시즌별 ΣS* 계산 -> List에 저장
        // 더 최신 시즌을 앞으로 오게 설정
        List<SeasonAdjustedScoreSummary> adjustedStatScores = new ArrayList<>(
                prevSeasons.stream().map(seasonYear -> {
                            Long adjustedSumScoreMilli = adjustedScoreSumMilliMap.get(seasonYear);
                            Integer teamGames = teamGamesMap.get(seasonYear);

                            // 해당 시즌 ΣS* 반환
                            return new SeasonAdjustedScoreSummary(seasonYear, adjustedSumScoreMilli, teamGames);
                        }).sorted((a, b) ->
                                Integer.compare(b.seasonYear(), a.seasonYear()))
                        .toList());

        return adjustedStatScores;
    }

    /**
     * 상장 계산에 쓸 조각만 남긴다 — 분자와 분모가 이 목록 하나를 같이 쓴다.
     * <p>
     * 순서가 계약이다: 국가대표 제외 → 제외 대회 제외 → 남은 포함 대회에서만 평점 결측 검사.
     * 뒤집으면 제외될 조각의 결측이 상장을 막는다 (케인 프리시즌 조각).
     */
    private List<SeasonCompetitionStats> includedStats(
            List<SeasonCompetitionStats> stats,
            ListingDataProvider listingDataProvider) {

        List<SeasonCompetitionStats> included = stats.stream()
                .filter(stat -> !loadTeam(stat.teamId(), listingDataProvider).isNational())
                .filter(stat -> competitionTypeOf(stat.leagueId()) != CompetitionType.EXCLUDED_FROM_ES0)
                .toList();

        included.stream()
                .filter(stat -> stat.appearances() > 0 && stat.avgRatingMilli() == null)
                .findAny()
                .ifPresent(stat -> {
                    throw new IllegalStateException(
                            "average rating missing in an included competition. leagueId=" + stat.leagueId());
                });

        return included;
    }

    /** 팀 카탈로그에 없으면 받아와서 저장한다 — {@code national} 판정에 쓴다. */
    private Team loadTeam(long teamId, ListingDataProvider listingDataProvider) {
        return teamRepository.findById(teamId)
                .orElseGet(() -> {
                    TeamInfo teamInfo = listingDataProvider.fetchTeam(teamId);

                    return teamRepository.save(Team.builder()
                            .apiFootballTeamId(teamInfo.apiFootballTeamId())
                            .name(teamInfo.name())
                            .national(teamInfo.national())
                            .build());
                });
    }

    /** 대회 유형 조회. 분류 행이 없으면 미판정이라 상장을 실패시킨다. */
    private CompetitionType competitionTypeOf(long leagueId) {
        return classificationRepository.findById(leagueId)
                .orElseThrow(() -> new IllegalStateException(
                        "league classification not found. leagueId=" + leagueId))
                .getCompetitionType();
    }

    /**
     * 한 시즌의 분자 ΣS* — 조각마다 {@code c}를 적용해 더한다 (D41).
     * <p>
     * 국내 컵은 자기 {@code leagueId}가 아니라 <b>같은 팀의 국내 리그</b> 강도를 쓰고,
     * UEFA 대회는 리그 강도를 아예 쓰지 않아서 스냅샷을 조회하지 않는다.
     */
    private long adjustedScoreSumMilli(
            List<SeasonCompetitionStats> includedStats,
            LocalDate strengthAsOfDate) {

        // <teamId, leagueId>
        Map<Long, Long> domesticLeagueIdByTeam = includedStats.stream()
                .filter(stat -> competitionTypeOf(stat.leagueId()) == CompetitionType.DOMESTIC_LEAGUE)
                .collect(Collectors.toMap(
                        SeasonCompetitionStats::teamId,
                        SeasonCompetitionStats::leagueId,
                        (first, second) -> first));

        return includedStats.stream()
                .mapToLong(stat -> {
                    CompetitionType competitionType = competitionTypeOf(stat.leagueId());

                    long leagueMultiplierMilli = switch (competitionType) {
                        case DOMESTIC_LEAGUE ->
                                strengthMultiplierMilli(stat.leagueId(), strengthAsOfDate);

                        // 국내 컵은 해당 국가 내의 팀들끼리 하는 대회라 소속 리그 강도를 가져와서 보정값을 곱한다.
                        // 여기에 보정값(factor)을 곱하는 건 coefficientFor가 한다.
                        case DOMESTIC_SUPER_CUP, DOMESTIC_CUP_PRIMARY, DOMESTIC_CUP_SECONDARY -> {
                            Long domesticLeagueId = domesticLeagueIdByTeam.get(stat.teamId());
                            if (domesticLeagueId == null) {
                                throw new IllegalStateException(
                                        "domestic league stat not found for a cup competition. teamId="
                                                + stat.teamId());
                            }
                            yield strengthMultiplierMilli(domesticLeagueId, strengthAsOfDate);
                        }

                        // 챔스는 어느 나라 팀이 나오든 챔스다 — 비UEFA 대륙 대항전과 클럽월드컵도 같은 논리로 계수가 이 값을 안 쓴다
                        case UEFA_CHAMPIONS_LEAGUE, UEFA_EUROPA_LEAGUE, UEFA_CONFERENCE_LEAGUE,
                                CONMEBOL_LIBERTADORES, AFC_CHAMPIONS_LEAGUE, CAF_CHAMPIONS_LEAGUE,
                                CONCACAF_CHAMPIONS_CUP, OFC_CHAMPIONS_LEAGUE,
                                FIFA_CLUB_WORLD_CUP -> 0L;

                        case EXCLUDED_FROM_ES0 -> throw new IllegalStateException(
                                "EXCLUDED_FROM_ES0 must be filtered out before coefficient lookup.");
                    };

                    long coefficientMilli = historicalScoreNormalizer.coefficientFor(
                            competitionType, leagueMultiplierMilli,
                            marketConfigService.getLong(competitionType.name()));

                    return historicalScoreNormalizer.adjustedTotalMilli(
                            statScoreCalculator.seasonAggregateMilli(stat), coefficientMilli);
                })
                .sum();
    }

    /** 리그 강도 조회 — 묶음은 이미 고정된 것을 받는다. 없으면 1.0으로 추측하지 않는다 (D41). */
    private long strengthMultiplierMilli(long leagueId, LocalDate asOfDate) {
        return leagueStrengthSnapshotRepository
                .findBySourceAndSourceAsOfDateAndLeagueId(strengthSource, asOfDate, leagueId)
                .orElseThrow(() -> new IllegalStateException(
                        "league strength snapshot not found. leagueId=" + leagueId))
                .getStrengthMultiplierMilli();
    }

    /** 한 시즌의 분모 G — 소속 구간별 팀 경기 수를 더한다. 브라이턴 28 + 웨스트햄 15 = 43. */
    private int teamGames(long playerId, int seasonYear,
                          List<SeasonCompetitionStats> includedStats,
                          ListingDataProvider listingDataProvider) {

        Set<Long> includedLeagueIds = includedStats.stream()
                .map(SeasonCompetitionStats::leagueId)
                .collect(Collectors.toSet());

        // 한 시즌에 두 팀 이상에 소속된 경우가 있다
        Set<Long> playedTeamIds = includedStats.stream()
                .filter(stat -> stat.appearances() > 0)
                .map(SeasonCompetitionStats::teamId)
                .collect(Collectors.toSet());

        // 시즌 범위 = 포함 대회 달력의 min(시작) ~ max(종료)
        List<CompetitionCalendar> calendar =
                listingDataProvider.fetchSeasonCalendar(seasonYear).stream()
                        .filter(c -> includedLeagueIds.contains(c.leagueId()))
                        .toList();
        if (calendar.isEmpty()) {
            throw new IllegalStateException("season calendar not found. season=" + seasonYear);
        }

        // 팀의 시즌 시작일과 종료일을 알아낸다.
        LocalDate seasonStart = calendar.stream()
                .map(CompetitionCalendar::startDate)
                .min(Comparator.naturalOrder()).orElseThrow();
        LocalDate seasonEnd = calendar.stream()
                .map(CompetitionCalendar::endDate)
                .max(Comparator.naturalOrder()).orElseThrow();

        // 한 시즌에 두 개 이상의 팀에 소속되었는지 판단한다.
        List<TransferRecord> transfers =
                listingDataProvider.fetchTransfers(playerId).stream()
                        .filter(t -> !t.date().isBefore(seasonStart) && !t.date().isAfter(seasonEnd))
                        .sorted(Comparator.comparing(TransferRecord::date))
                        .toList();
        if (transfers.isEmpty() && playedTeamIds.size() != 1) {
            throw new IllegalStateException("cannot resolve affiliation. teamIds=" + playedTeamIds);
        }

        // 소속 구간 팀 = {첫 이적의 teams.out} ∪ {모든 이적의 teams.in}
        Set<Long> periodTeamIds = transfers.isEmpty()
                ? playedTeamIds
                : Stream.concat(
                        Stream.of(transfers.getFirst().teamOutId()),
                        transfers.stream().map(TransferRecord::teamInId))
                .collect(Collectors.toSet());
        if (!periodTeamIds.containsAll(playedTeamIds)) {
            throw new IllegalStateException("stat teams not covered by affiliation periods. statTeams="
                    + playedTeamIds + " periodTeams=" + periodTeamIds);
        }

        // 구간 i의 경기 수를 세서 전부 더한다.
        // 이적 당일은 새 팀 소속이라 이전 구간을 전날에서 끊는다
        return IntStream.rangeClosed(0, transfers.size())
                .map(i -> {
                    long periodTeamId = i > 0
                            ? transfers.get(i - 1).teamInId()
                            : (transfers.isEmpty()
                               ? playedTeamIds.iterator().next()
                               : transfers.getFirst().teamOutId());
                    LocalDate from = i > 0 ? transfers.get(i - 1).date() : seasonStart;
                    LocalDate to = i < transfers.size()
                            ? transfers.get(i).date().minusDays(1)
                            : seasonEnd;

                    return countFixtures(
                            periodTeamId, seasonYear, from, to, listingDataProvider);
                })
                .sum();
    }

    /** 한 소속 구간의 경기 수 — 끝난 경기·구간 안·포함 대회만 센다. */
    private int countFixtures(
            long teamId,
            int seasonYear,
            LocalDate from,
            LocalDate to,
            ListingDataProvider listingDataProvider
    ) {
        Set<String> finished = Set.of("FT", "AET", "PEN");  // 정규·연장·승부차기 종료

        return (int) listingDataProvider.fetchTeamSeasonFixtures(teamId, seasonYear).stream()
                .filter(f -> finished.contains(f.statusShort()))
                .filter(f -> !f.kickoffDate().isBefore(from) && !f.kickoffDate().isAfter(to))
                .filter(f -> competitionTypeOf(f.leagueId()) != CompetitionType.EXCLUDED_FROM_ES0)
                .count();
    }

}
