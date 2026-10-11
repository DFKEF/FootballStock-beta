package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.bot.service.BotSetupService;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.bot.service.BotOrderService;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.domain.Es0SeasonInputSnapshot;
import com.dfkef.footballstock.player.domain.ListingCheckStatus;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.domain.Team;
import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.dto.AdminPlayerResponse;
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
import com.dfkef.footballstock.user.service.NotificationService;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Min;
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

/**
 * 선수 상장(IPO)과 종목 봇 강도 조절을 담당한다.
 * <p>
 * <b>호출하는 곳</b> — {@code AdminPlayerController}(상장 확인·상장·봇 강도), {@code ManualListingService}(수동 상장).
 * <p>
 * 상장은 한 트랜잭션 안에서 과거 두 시즌 성적으로 E[S]₀를 계산하고, 상장가·배당 단가 D를 동결하고,
 * 주식을 발행하고, 봇 41마리를 만든다. 중간에 하나라도 실패하면 선수 행까지 전부 되돌린다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ListingService {

    private final PlayerRepository playerRepository;
    private final BotOrderService botOrderService;
    private final TeamRepository teamRepository;
    private final CompetitionClassificationRepository classificationRepository;
    private final LeagueStrengthSnapshotRepository leagueStrengthSnapshotRepository;
    private final Es0SeasonInputSnapshotRepository es0SeasonInputSnapshotRepository;

    private final MarketConfigService marketConfigService;
    private final AccountTransactionService accountTransactionService;
    private final BotSetupService botSetupService;

    private final StatScoreCalculator statScoreCalculator;
    private final HistoricalScoreNormalizer historicalScoreNormalizer;
    private final Es0Calculator es0Calculator;
    private final NotificationService notificationService;
    private final Clock clock;

    private final String strengthSource = "OPTA";

    /**
     * 선수를 상장한다 (IPO, §3.2) — 하나의 {@code @Transactional}로 계산과 저장을 조립한다.
     * <p>
     * 최근 2시즌의 <b>공식 클럽 경기</b>로 {@code E[S]₀}를 산정하고, 상장가·발행량·배당 단가
     * {@code D}를 함께 확정한다. {@code E[S]₀}와 {@code D}는 이 시점에 한 번 계산해
     * <b>영구 동결</b>한다 (D3/D11).
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>같은 외부 선수 번호가 이미 상장돼 있으면 거절({@code DUPLICATE_LISTING})
     *   <li>기준 시즌(7월 컷오프)을 정하고, 선수가 뛴 시즌 중 그 이하의 최신 두 시즌을 고른다
     *   <li>두 시즌의 대회별 스탯을 provider에서 받는다
     *   <li>리그 강도 묶음 날짜를 한 번 고정한다
     *   <li>시즌마다 분자 ΣS*(대회별 c 적용)와 분모 G(소속 구간 팀 경기 수)를 계산한다
     *   <li>{@code Es0Calculator}로 E[S]₀, 상장가 = floor(몸값(k) ÷ 10), D = 상장가 × 0.2% ÷ E[S]₀
     *   <li>{@code Player} 저장({@code HIGH}·{@code LISTED})
     *   <li>주식 발행 거래 기록: {@code SHARE_ISSUER} −발행량 / {@code TREASURY} +발행량
     *   <li>{@code BotSetupService.setupBots} — 봇 41마리 계정·지갑·설정, 시장조성 봇 30% 주식·운영 현금, 방향성 봇 현금
     *   <li>시즌별 계산 입력을 {@code es0_season_input}에 영수증으로 저장(D46)
     * </ol>
     * <p>
     * <b>반드시 이 순서로 걸러야 한다:</b>
     * <ol>
     *   <li>{@link ListingDataProvider#fetchTeam}의 {@code national}이 참인 조각 제외
     *   <li>미분류 대회는 경고 후 제외하고, {@code EXCLUDED_FROM_ES0}인 조각도 제외
     *   <li>남은 <b>포함 대회</b>에서만 평점 결측을 검사
     * </ol>
     * 순서가 뒤집히면 제외될 조각의 결측이 상장을 막는다 (케인 프리시즌 조각).
     * 제외 분류는 <b>분자와 분모 양쪽에</b> 같이 적용한다.
     * <p>
     * <b>상장을 실패시키는 조건:</b>
     * <ul>
     *   <li>미분류·제외 대회를 빼고 나면 해당 시즌에 포함할 대회가 없다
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
     * 주식·현금 발행 기록은 <b>출처가 다르다</b>: 주식은 {@code SHARE_ISSUER → TREASURY}
     * 전량 후 {@code TREASURY → 시장조성 봇} 30%({@code reason=IPO_ALLOC}), 현금은
     * {@code LIQUIDITY_POOL → 시장조성 봇}({@code reason=MM_FUNDING})이다. 국고에서
     * 현금을 빼면 국고 잔고가 "매도 대금 − 지원액"으로 뭉개져 통화 지표가 안 보인다 (D44).
     *
     * @param request 상장할 선수 표시 정보와 몸값
     * @param playerSeasonStatsProvider 시즌별 선수 통계 공급자
     * @param listingDataProvider 팀·이적·경기·시즌 기간 공급자
     * @return 생성된 선수 ID와 실제 계산에서 제외한 미분류 대회 경고
     */
    @Transactional
    public AdminPlayerResponse.ListingResult listPlayer(
            ListingRequest request,
            PlayerSeasonStatsProvider playerSeasonStatsProvider,
            ListingDataProvider listingDataProvider
    ) {
        long playerId = request.externalPlayerId();
        // 최소 몸값 미만의 입력과 0pt 상장은 외부 조회·저장 전에 막는다.
        long listingPrice = calculateListingPricePt(request.marketValueEurK());
        // 지금 진행 중인 단계 이름. 실패하면 catch의 로그에 어느 단계에서 멈췄는지 남긴다.
        String progress = "DUPLICATE_CHECK";

        try {
            // 중복 상장은 외부 데이터 조회와 자산 변동 전에 막는다.
            if (playerRepository.existsByExternalPlayerId(playerId)) {
                throw new BusinessException(ErrorCode.DUPLICATE_LISTING);
            }
            log.info("Player listing progress. externalPlayerId={}, progress={}, status=COMPLETED",
                    playerId, progress);

            // 저장 전에 공급자가 현재 소속을 다시 확인한다. 수동 공급자는 준비된 입력만 읽는다.
            progress = "CURRENT_CLUB_CHECK";
            PlayerListingInfo playerInfo = fetchPlayerListingInfo(
                    playerId, request.selectedTeamId(), listingDataProvider);
            log.info("Player listing progress. externalPlayerId={}, progress={}, status=COMPLETED, teamId={}",
                    playerId, progress, playerInfo.externalTeamId());

            /*
                 기준 시즌은 7월 1일 컷오프로 정하고, 실제 시즌은 그 선수가 뛴 시즌 목록에서 고른다.
                 추춘제(5월 종료)든 춘추제(12월 종료)든 이 시점엔 이미 끝나 있어서
                 진행 중인 시즌의 미완성 분모가 동결되는 일이 없다. 챔스 결승이 6월 초로 밀리는 해도 안전하다.

                 대가: 1~6월에 춘추제 리그(브라질·MLS 등) 선수를 상장하면 작년 12월에 끝난 시즌 대신
                 그 전 시즌을 쓴다. 틀린 값이 아니라 묵은 값이라 감수한다.
                 좁히려면 competition.season_cycle을 보고 컷오프를 리그별로 가르면 된다.
             */

            progress = "SEASON_SELECTION";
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
            log.info("Player listing progress. externalPlayerId={}, progress={}, status=COMPLETED, "
                            + "baseSeason={}, selectedSeasons={}",
                    playerId, progress, baseSeason, prevSeasons);

            // 시즌 및 대회별 스텟 Fetch,
            progress = "SEASON_STATS_FETCH";
            Map<Integer, List<SeasonCompetitionStats>> seasonStatsListMap =
                    prevSeasons.parallelStream()
                            .collect(Collectors.toMap(
                                    seasonYear -> seasonYear,
                                    seasonYear -> playerSeasonStatsProvider.fetchSeasonStats(playerId, seasonYear)
                            ));
            log.info("Player listing progress. externalPlayerId={}, progress={}, status=COMPLETED, seasons={}",
                    playerId, progress, seasonStatsListMap.keySet());


            // 리그 강도 묶음은 상장 1회당 한 번만 고정한다 — 리그마다 다시 찾으면 묶음이 섞인다
            progress = "STRENGTH_SNAPSHOT";
            LocalDate strengthAsOfDate = leagueStrengthSnapshotRepository
                    .findLatestSourceAsOfDate(strengthSource)
                    .orElseThrow(() -> new IllegalStateException(
                            "league strength snapshot not found. source=" + strengthSource));
            log.info("Player listing progress. externalPlayerId={}, progress={}, status=COMPLETED, "
                            + "source={}, asOfDate={}",
                    playerId, progress, strengthSource, strengthAsOfDate);

            // 분류표는 이번 계산 전체에서 같은 목록을 사용한다. 경고는 호출 안에서만 모은다.
            Map<Long, CompetitionType> competitionTypes = loadCompetitionTypes();
            List<AdminPlayerResponse.ListingWarning> warnings = new ArrayList<>();

            // 시즌별 보정 점수 합계와 소속 팀 경기 수를 최신 시즌 순으로 준비한다.
            progress = "SEASON_SCORE_CALCULATION";
            List<SeasonAdjustedScoreSummary> adjustedStatScores =
                    calculateSeasonAdjustedScores(
                            playerId, prevSeasons, seasonStatsListMap, strengthAsOfDate,
                            listingDataProvider, true, competitionTypes, warnings);
            log.info("Player listing progress. externalPlayerId={}, progress={}, status=COMPLETED, summaries={}",
                    playerId, progress, adjustedStatScores);

            // E[S]₀ 최종 계산
            progress = "LISTING_VALUE_CALCULATION";
            SeasonAdjustedScoreSummary prevSeason = adjustedStatScores.getFirst();
            SeasonAdjustedScoreSummary prevPrevSeason = adjustedStatScores.getLast();
            long es0_value = es0Calculator.calculateMilli(
                    prevSeason.adjustedScoreSumMilli(), prevSeason.teamGames(),
                    prevPrevSeason.adjustedScoreSumMilli(), prevPrevSeason.teamGames());

            // 상장가, 발행량, 배당 단가 설정
            long totalShares = marketConfigService.getLong("total_shares_value");
            long D = Math.floorDiv(
                    Math.multiplyExact(listingPrice, 2_000L),
                    es0_value
            );
            log.info("Player listing progress. externalPlayerId={}, progress={}, status=COMPLETED, "
                            + "es0BaselineMilli={}, listingPrice={}, totalShares={}, dividendUnit={}",
                    playerId, progress, es0_value, listingPrice, totalShares, D);

            // 현재 소속 정규리그는 과거 시즌 계산값과 구분해 팀 카탈로그에 저장한다.
            if (playerInfo.externalTeamId() != null && playerInfo.currentLeagueId() != null) {
                Team currentTeam = loadTeam(playerInfo.externalTeamId(), listingDataProvider, true);
                currentTeam.updateCurrentLeague(playerInfo.currentLeagueId());
            }

            // E[S]₀와 D는 여기서 한 번 고정하고 이후 갱신하지 않는다 (D3/D11)
            progress = "PLAYER_SAVE";
            Player player = playerRepository.save(Player.builder()
                    .externalPlayerId(playerId)
                    .externalTeamId(playerInfo.externalTeamId())
                    .name(playerInfo.name())
                    .photoUrl(playerInfo.photoUrl())
                    .team(playerInfo.team())
                    .position(playerInfo.position())
                    .marketValueEurK(request.marketValueEurK())
                    .listingPrice(listingPrice)
                    .totalShares(totalShares)
                    .es0BaselineMilli(es0_value)
                    .dividendUnit(D)
                    .botIntensity(BotIntensity.HIGH)
                    .status(PlayerStatus.LISTED)
                    .listedAt(clock.instant())
                    .build());
            log.info("Player listing progress. externalPlayerId={}, progress={}, status=COMPLETED, playerId={}",
                    playerId, progress, player.getId());

            // 주식 발행: SHARE_ISSUER -> TREASURY 전량
            progress = "SHARE_ISSUE";
            accountTransactionService.record(null, List.of(
                    new EntryLine(
                            TransactionReason.SHARE_ISSUE, AccountType.SHARE_ISSUER,
                            null, player, 0L, -totalShares),
                    new EntryLine(
                            TransactionReason.SHARE_ISSUE, AccountType.TREASURY,
                            null, player, 0L, totalShares)));
            log.info("Player listing progress. externalPlayerId={}, progress={}, status=COMPLETED, totalShares={}",
                    playerId, progress, totalShares);

            // 상장 직후 시장조성 봇의 주식과 운영 현금을 같은 트랜잭션으로 배정한다.
            // 시즌별 출전 수·팀 경기 수는 Value 실험의 초기 전망(p₀) 입력으로 함께 넘긴다.
            progress = "BOT_PROVISIONING";
            botSetupService.setupBots(player, adjustedStatScores);
            log.info("Player listing progress. externalPlayerId={}, progress={}, status=COMPLETED, playerId={}",
                    playerId, progress, player.getId());

            // 동결된 값의 근거를 남긴다 (D46)
            progress = "SEASON_INPUT_SAVE";
            es0SeasonInputSnapshotRepository.saveAll(adjustedStatScores.stream()
                    .map(summary -> Es0SeasonInputSnapshot.builder()
                            .playerId(player.getId())
                            .seasonYear(summary.seasonYear())
                            .adjustedScoreSumMilli(summary.adjustedScoreSumMilli())
                            .teamGames(summary.teamGames())
                            .appearances(summary.appearances())
                            .statsProvider(playerSeasonStatsProvider.providerKey())
                            .strengthSource(strengthSource)
                            .strengthSourceAsOfDate(strengthAsOfDate)
                            .build())
                    .toList());
            adjustedStatScores.forEach(summary -> summary.competitionIds().forEach(leagueId ->
                    es0SeasonInputSnapshotRepository.saveCompetition(
                            player.getId(), summary.seasonYear(), leagueId)));
            log.info("Player listing progress. externalPlayerId={}, progress={}, status=COMPLETED, snapshotCount={}",
                    playerId, progress, adjustedStatScores.size());

            progress = "LISTING_COMPLETED";
            log.info("Player listing progress. externalPlayerId={}, progress={}, status=COMPLETED, "
                            + "playerId={}, listingPrice={}",
                    playerId, progress, player.getId(), listingPrice);
            return new AdminPlayerResponse.ListingResult(player.getId(), sortedWarnings(warnings));
        } catch (RuntimeException exception) {
            log.error("Player listing failed. externalPlayerId={}, progress={}, reason={}",
                    playerId, progress, exception.getMessage(), exception);
            throw exception;
        }
    }

    /** 상장과 같은 계산기를 사용하되 저장 없이 검사 결과와 동결 예정값을 보여준다. */
    @Transactional(readOnly = true)
    public AdminPlayerResponse.ListingPreview previewListing(
            ListingRequest request,
            PlayerSeasonStatsProvider playerSeasonStatsProvider,
            ListingDataProvider listingDataProvider
    ) {
        long playerId = request.externalPlayerId();
        // 실제 상장과 같은 입력 범위·가격 내림 규칙으로 검사한다.
        long listingPrice = calculateListingPricePt(request.marketValueEurK());
        List<AdminPlayerResponse.Check> checks = new ArrayList<>();
        boolean duplicate = playerRepository.existsByExternalPlayerId(playerId);
        checks.add(new AdminPlayerResponse.Check("DUPLICATE_LISTING",
                duplicate ? ListingCheckStatus.FAILED : ListingCheckStatus.PASSED,
                duplicate ? "Player is already listed" : ""));

        // 실제 상장처럼 현재 소속을 확인하되 프로필·팀 카탈로그는 저장하지 않는다.
        try {
            fetchPlayerListingInfo(playerId, request.selectedTeamId(), listingDataProvider);
            checks.add(new AdminPlayerResponse.Check("CURRENT_CLUB", ListingCheckStatus.PASSED, ""));
        } catch (RuntimeException exception) {
            checks.add(new AdminPlayerResponse.Check("CURRENT_CLUB", ListingCheckStatus.FAILED,
                    exception.getMessage()));
        }

        // 상장 대상 시즌과 리그 강도 묶음을 서로 독립적으로 검사한다.
        LocalDate today = LocalDate.now(clock);
        int baseSeason = today.getMonthValue() >= 7 ? today.getYear() - 1 : today.getYear() - 2;
        List<Integer> seasons;
        try {
            seasons = playerSeasonStatsProvider.fetchSeasons(playerId).stream()
                    .filter(season -> season <= baseSeason)
                    .sorted(Comparator.reverseOrder())
                    .limit(2)
                    .sorted()
                    .toList();
            checks.add(new AdminPlayerResponse.Check("ELIGIBLE_SEASONS",
                    seasons.size() == 2 ? ListingCheckStatus.PASSED : ListingCheckStatus.FAILED,
                    seasons.size() == 2 ? "" : "Two completed seasons are required"));
        } catch (RuntimeException exception) {
            seasons = List.of();
            checks.add(new AdminPlayerResponse.Check(
                    "ELIGIBLE_SEASONS", ListingCheckStatus.FAILED, exception.getMessage()));
        }

        LocalDate strengthAsOfDate = leagueStrengthSnapshotRepository
                .findLatestSourceAsOfDate(strengthSource).orElse(null);
        checks.add(new AdminPlayerResponse.Check("STRENGTH_SNAPSHOT",
                strengthAsOfDate == null ? ListingCheckStatus.FAILED : ListingCheckStatus.PASSED,
                strengthAsOfDate == null ? "Latest Opta snapshot is missing" : ""));

        // DB 조회 실패를 분류표가 비어 있는 상태로 바꾸지 않는다.
        Map<Long, CompetitionType> competitionTypes = loadCompetitionTypes();
        List<AdminPlayerResponse.ListingWarning> warnings = new ArrayList<>();
        List<SeasonAdjustedScoreSummary> summaries = new ArrayList<>();
        for (int seasonYear : seasons) {
            List<SeasonCompetitionStats> stats;
            try {
                stats = playerSeasonStatsProvider.fetchSeasonStats(playerId, seasonYear);
                checks.add(new AdminPlayerResponse.Check(
                        "SEASON_STATS_" + seasonYear, ListingCheckStatus.PASSED, ""));
            } catch (RuntimeException exception) {
                checks.add(new AdminPlayerResponse.Check("SEASON_STATS_" + seasonYear,
                        ListingCheckStatus.FAILED, exception.getMessage()));
                checks.add(new AdminPlayerResponse.Check("SCORE_" + seasonYear,
                        ListingCheckStatus.SKIPPED, "Season stats unavailable"));
                checks.add(new AdminPlayerResponse.Check("TEAM_GAMES_" + seasonYear,
                        ListingCheckStatus.SKIPPED, "Season stats unavailable"));
                continue;
            }

            // 시즌 입력의 팀·대회 분류·필수 평점을 모두 확인한다.
            boolean seasonInputsValid = true;
            boolean ratingsValid = true;
            for (SeasonCompetitionStats stat : stats) {
                String item = seasonYear + "_" + stat.teamId() + "_" + stat.leagueId();
                Team team = null;
                try {
                    team = loadTeam(stat.teamId(), listingDataProvider, false);
                    checks.add(new AdminPlayerResponse.Check("TEAM_" + item, ListingCheckStatus.PASSED, ""));
                } catch (RuntimeException exception) {
                    checks.add(new AdminPlayerResponse.Check(
                            "TEAM_" + item, ListingCheckStatus.FAILED, exception.getMessage()));
                    seasonInputsValid = false;
                }

                CompetitionType type = null;
                if (team != null && team.isNational()) {
                    checks.add(new AdminPlayerResponse.Check("CLASSIFICATION_" + item,
                            ListingCheckStatus.SKIPPED, "National team stats are excluded"));
                } else if (team != null) {
                    type = competitionTypes.get(stat.leagueId());
                    boolean includedCompetition = isIncludedCompetition(
                            stat.leagueId(), seasonYear, competitionTypes, warnings);
                    checks.add(new AdminPlayerResponse.Check("CLASSIFICATION_" + item,
                            includedCompetition ? ListingCheckStatus.PASSED : ListingCheckStatus.SKIPPED,
                            type == null ? "분류되지 않은 대회라 상장 계산에서 제외했습니다."
                                    : type == CompetitionType.EXCLUDED_FROM_ES0 ? "Competition is excluded" : ""));
                }

                if (type == null || type == CompetitionType.EXCLUDED_FROM_ES0) {
                    checks.add(new AdminPlayerResponse.Check("RATING_" + item,
                            ListingCheckStatus.SKIPPED, "Competition is excluded or unclassified"));
                } else if (stat.appearances() > 0 && stat.avgRatingMilli() == null) {
                    checks.add(new AdminPlayerResponse.Check("RATING_" + item,
                            ListingCheckStatus.FAILED, "Average rating is missing"));
                    ratingsValid = false;
                } else {
                    checks.add(new AdminPlayerResponse.Check("RATING_" + item, ListingCheckStatus.PASSED, ""));
                }
            }

            if (!seasonInputsValid) {
                checks.add(new AdminPlayerResponse.Check("SCORE_" + seasonYear,
                        ListingCheckStatus.SKIPPED, "Season input failed"));
                checks.add(new AdminPlayerResponse.Check("TEAM_GAMES_" + seasonYear,
                        ListingCheckStatus.SKIPPED, "Season input failed"));
                continue;
            }

            List<SeasonCompetitionStats> included = stats.stream()
                    .filter(stat -> !loadTeam(stat.teamId(), listingDataProvider, false).isNational())
                    .filter(stat -> isIncludedCompetition(stat.leagueId(), seasonYear, competitionTypes, warnings))
                    .toList();
            if (included.isEmpty()) {
                checks.add(new AdminPlayerResponse.Check("INCLUDED_COMPETITIONS_" + seasonYear,
                        ListingCheckStatus.FAILED, "상장 계산에 포함할 대회가 없습니다"));
                checks.add(new AdminPlayerResponse.Check("SCORE_" + seasonYear,
                        ListingCheckStatus.SKIPPED, "상장 계산에 포함할 대회가 없습니다"));
                checks.add(new AdminPlayerResponse.Check("TEAM_GAMES_" + seasonYear,
                        ListingCheckStatus.SKIPPED, "상장 계산에 포함할 대회가 없습니다"));
                continue;
            }
            Long score = null;
            if (!ratingsValid) {
                checks.add(new AdminPlayerResponse.Check("SCORE_" + seasonYear,
                        ListingCheckStatus.SKIPPED, "Average rating is missing"));
            } else if (strengthAsOfDate == null) {
                checks.add(new AdminPlayerResponse.Check("SCORE_" + seasonYear,
                        ListingCheckStatus.SKIPPED, "Strength snapshot unavailable"));
            } else {
                try {
                    score = adjustedScoreSumMilli(included, strengthAsOfDate, competitionTypes);
                    checks.add(new AdminPlayerResponse.Check("SCORE_" + seasonYear, ListingCheckStatus.PASSED, ""));
                } catch (RuntimeException exception) {
                    checks.add(new AdminPlayerResponse.Check("SCORE_" + seasonYear,
                            ListingCheckStatus.FAILED, exception.getMessage()));
                }
            }

            Integer games = null;
            try {
                int warningsBeforeFixtures = warnings.size();
                games = teamGames(playerId, seasonYear, included, listingDataProvider, competitionTypes, warnings);
                // 선수 성적에 없던 대회도 팀 일정에서 제외했다면 검사 결과에 드러낸다.
                for (int index = warningsBeforeFixtures; index < warnings.size(); index++) {
                    AdminPlayerResponse.ListingWarning warning = warnings.get(index);
                    checks.add(new AdminPlayerResponse.Check(
                            "CLASSIFICATION_FIXTURE_" + warning.seasonYear() + "_" + warning.competitionId(),
                            ListingCheckStatus.SKIPPED, warning.message()));
                }
                if (games <= 0) {
                    throw new IllegalArgumentException("Team games must be positive");
                }
                checks.add(new AdminPlayerResponse.Check("TEAM_GAMES_" + seasonYear, ListingCheckStatus.PASSED, ""));
            } catch (RuntimeException exception) {
                checks.add(new AdminPlayerResponse.Check("TEAM_GAMES_" + seasonYear,
                        ListingCheckStatus.FAILED, exception.getMessage()));
            }

            if (score != null && games != null) {
                Set<Long> competitionIds = included.stream()
                        .map(SeasonCompetitionStats::leagueId)
                        .collect(Collectors.toSet());
                summaries.add(new SeasonAdjustedScoreSummary(
                        seasonYear, score, games, appearances(included), competitionIds));
            }
        }

        // 두 시즌이 모두 계산된 경우에만 E[S]₀와 D를 제시한다.
        summaries.sort(Comparator.comparingInt(SeasonAdjustedScoreSummary::seasonYear).reversed());
        long totalShares = marketConfigService.getLong("total_shares_value");
        Long es0 = null;
        Long dividendUnit = null;
        if (seasons.size() == 2 && summaries.size() == 2) {
            try {
                SeasonAdjustedScoreSummary recent = summaries.getFirst();
                SeasonAdjustedScoreSummary older = summaries.getLast();
                es0 = es0Calculator.calculateMilli(recent.adjustedScoreSumMilli(), recent.teamGames(),
                        older.adjustedScoreSumMilli(), older.teamGames());
                dividendUnit = Math.floorDiv(Math.multiplyExact(listingPrice, 2_000L), es0);
                checks.add(new AdminPlayerResponse.Check("LISTING_VALUES", ListingCheckStatus.PASSED, ""));
            } catch (RuntimeException exception) {
                checks.add(new AdminPlayerResponse.Check(
                        "LISTING_VALUES", ListingCheckStatus.FAILED, exception.getMessage()));
            }
        } else {
            checks.add(new AdminPlayerResponse.Check("LISTING_VALUES",
                    ListingCheckStatus.SKIPPED, "Two complete seasons are required"));
        }

        boolean valid = es0 != null && dividendUnit != null
                && checks.stream().noneMatch(check -> check.status() == ListingCheckStatus.FAILED);
        return new AdminPlayerResponse.ListingPreview(es0, dividendUnit, listingPrice,
                totalShares, valid, List.copyOf(checks), List.copyOf(summaries),
                playerSeasonStatsProvider.providerKey(), strengthSource, strengthAsOfDate, sortedWarnings(warnings));
    }

    /**
     * 선수의 봇 강도를 변경한다 (D10).
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>문자열을 {@code HIGH}/{@code LOW}/{@code OFF}로 바꾼다 — 그 밖의 값이면 {@code INVALID_BOT_INTENSITY}
     *   <li>선수 행을 잠근다 — 봇 주문 접수와 같은 락이라 전환 순간에 새 봇 주문이 끼어들지 못한다
     *   <li>강도를 바꾼다
     *   <li>{@code OFF}로 바꿀 때와 {@code HIGH → LOW}로 내릴 때 이 종목의 봇 활성 주문을 한 번에 취소한다
     *       (OFF는 격리, HIGH→LOW는 예전 HIGH 수량 호가를 남기지 않기 위해서다)
     * </ol>
     * <b>호출하는 곳</b> — {@code AdminPlayerController}({@code PATCH /api/admin/players/{id}/bot-intensity}).
     *
     * @param playerId  대상 선수 ID(내부 ID)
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
            botOrderService.cancelActiveBotOrders(playerId);
        }
        log.info("Bot intensity changed. playerId={}, previousIntensity={}, targetIntensity={}",
                playerId, previousIntensity, targetIntensity);
    }

    /** 선수 행을 잠근 뒤 신규 주문 가능 상태를 변경한다. */
    @Transactional
    public void changeTradingStatus(long playerId, String status) {
        changeTradingStatus(playerId, status, null);
    }

    /**
     * 선수 락 아래 거래 상태와 정지 사유·최초 시각을 함께 변경한다.
     * <p>사유는 생략할 수 있지만, 주면 1~255자여야 한다. 정지 시각·사유를 어떻게 남길지는 {@code Player.changeTradingStatus}가 정한다.
     * <p><b>호출하는 곳</b>: {@code AdminPlayerController.changeTradingStatus}({@code PATCH /api/admin/players/{id}/trading-status}),
     * 인자 2개짜리 {@code changeTradingStatus}(사유 없음).
     */
    @Transactional
    public void changeTradingStatus(long playerId, String status, String reason) {
        // 사유를 줬다면 비어 있거나 너무 길지 않아야 한다.
        if (reason != null && (reason.isBlank() || reason.length() > 255)) {
            throw new BusinessException(ErrorCode.INVALID_TRADING_STOP_REASON);
        }
        PlayerStatus targetStatus;
        try {
            targetStatus = PlayerStatus.valueOf(status);
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new BusinessException(ErrorCode.INVALID_TRADING_STATUS);
        }

        // 주문 접수와 같은 선수 행 잠금으로 상태 전환을 직렬화한다.
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        PlayerStatus previousStatus = player.getStatus();
        player.changeTradingStatus(targetStatus, reason, clock.instant());

        // 같은 상태의 반복 요청이나 사유 보완은 새 상태 변경으로 알리지 않는다.
        if (previousStatus != targetStatus) {
            notificationService.notifyPlayerStatusChanged(playerId, player.getName(), targetStatus);
        }

        log.info("Player trading status changed. playerId={}, previousStatus={}, status={}, reasonGiven={}",
                playerId, previousStatus, targetStatus, reason != null);
    }

    /**
     * API-Football 선수 정보를 상장 확인용 요청으로 만든다.
     * <p>
     * 이름·사진·최근 시즌의 팀·포지션은 API 응답에서 채우고, 몸값은 관리자가 입력한 값을
     * 사용한다. 관리자가 선수 정보를 확인한 뒤 같은 {@link ListingRequest}를
     * {@link #listPlayer(ListingRequest, PlayerSeasonStatsProvider, ListingDataProvider)}에 전달한다.
     * <p>
     * <b>호출하는 곳</b> — {@code AdminPlayerController}({@code POST /api/admin/players/list-player/get-profile}). 저장은 하지 않는다.
     *
     * @param externalPlayerId API-Football {@code player.id}
     * @param marketValueEurK 관리자 입력 몸값(천 유로 단위, 최소 10k)
     * @param listingDataProvider 선수 표시 정보 공급자
     * @return 관리자 확인 화면에 표시할 상장 요청
     */
    @Transactional(readOnly = true)
    public ListingRequest getListingRequest(
            @Positive long externalPlayerId,
            @Min(10) int marketValueEurK,
            ListingDataProvider listingDataProvider
    ) {
        return getListingRequest(externalPlayerId, marketValueEurK, null, listingDataProvider);
    }

    /** 관리자 선택 ID를 후보와 다시 검증해 표시 정보와 함께 반환한다. 저장은 하지 않는다. */
    @Transactional(readOnly = true)
    public ListingRequest getListingRequest(
            @Positive long externalPlayerId, @Min(10) int marketValueEurK,
            @Positive Long selectedTeamId, ListingDataProvider listingDataProvider) {
        // 표시 정보 조회에서도 실제 상장과 같은 최소 몸값을 적용한다.
        calculateListingPricePt(marketValueEurK);
        // api에서 관리자가 알아온 playerId로 GET요청 날려서 받아와야함
        PlayerListingInfo playerInfo =
                fetchPlayerListingInfo(externalPlayerId, selectedTeamId, listingDataProvider);

        return new ListingRequest(
                playerInfo.externalPlayerId(),
                playerInfo.name(),
                playerInfo.photoUrl(),
                playerInfo.team(),
                playerInfo.position(),
                marketValueEurK,
                selectedTeamId);
    }

    /** 프로필·미리보기·실제 상장의 선택 전달 경로. 선택이 없으면 기존 공급자 계약을 그대로 사용한다. */
    private PlayerListingInfo fetchPlayerListingInfo(long externalPlayerId, Long selectedTeamId,
                                                   ListingDataProvider listingDataProvider) {
        return selectedTeamId == null
                ? listingDataProvider.fetchPlayerListingInfo(externalPlayerId)
                : listingDataProvider.fetchPlayerListingInfo(externalPlayerId, selectedTeamId);
    }

    /**
     * 관리자 선택을 재검증하고 기존 선수의 현재 프로필·팀 카탈로그·리그만 변경한다.
     * 선수 락을 먼저 획득해 조회 중 동기화가 소속을 덮어쓰지 못하게 한다. 동결값과 자산은 바꾸지 않는다.
     * @param playerId 내부 선수 ID
     * @param externalTeamId 선택한 외부 팀 ID
     * @param listingDataProvider 현재 클럽 확인 공급자
     */
    @Transactional
    public void changeCurrentClub(long playerId, @Positive long externalTeamId,
                                  ListingDataProvider listingDataProvider) {
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        PlayerListingInfo playerInfo = fetchPlayerListingInfo(
                player.getExternalPlayerId(), externalTeamId, listingDataProvider);
        if (playerInfo.externalTeamId() == null || playerInfo.externalTeamId() != externalTeamId) {
            throw new BusinessException(ErrorCode.INVALID_CURRENT_CLUB);
        }
        Team currentTeam = loadTeam(externalTeamId, listingDataProvider, true);
        currentTeam.updateCurrentLeague(playerInfo.currentLeagueId());
        player.updateCurrentProfile(externalTeamId, playerInfo.team(), playerInfo.position(), playerInfo.photoUrl());
    }

    /**
     * 입력 몸값(k)을 상장가(pt)로 내림한다. 미리보기·실제 상장·프로필 조회가 함께 사용한다.
     *
     * @param marketValueEurK 입력 몸값(천 유로 단위, 최소 10k)
     * @return 정수 상장가(pt)
     */
    private long calculateListingPricePt(int marketValueEurK) {
        if (marketValueEurK < 10) {
            throw new IllegalArgumentException("marketValueEurK must be at least 10.");
        }
        return Math.floorDiv(marketValueEurK, 10L);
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
            ListingDataProvider listingDataProvider,
            boolean persistMissingTeams,
            Map<Long, CompetitionType> competitionTypes,
            List<AdminPlayerResponse.ListingWarning> warnings
    ) {
        // 조각 필터는 한 번만 돌리고 분자와 분모가 같은 목록을 쓴다
        Map<Integer, List<SeasonCompetitionStats>> includedStatsMap =
                prevSeasons.stream()
                        .collect(Collectors.toMap(
                                seasonYear -> seasonYear,
                                seasonYear -> includedStats(
                                        seasonStatsListMap.get(seasonYear), listingDataProvider, persistMissingTeams,
                                        seasonYear, competitionTypes, warnings)
                        ));

        // 분자 구하기
        Map<Integer, Long> adjustedScoreSumMilliMap = prevSeasons.stream()
                .collect(Collectors.toMap(
                        seasonYear -> seasonYear,
                        seasonYear -> adjustedScoreSumMilli(
                                includedStatsMap.get(seasonYear), strengthAsOfDate, competitionTypes)
                ));

        // 분모 구하기
        Map<Integer, Integer> teamGamesMap = prevSeasons.stream()
                .collect(Collectors.toMap(
                        seasonYear -> seasonYear,
                        seasonYear -> teamGames(
                                playerId, seasonYear, includedStatsMap.get(seasonYear),
                                listingDataProvider, competitionTypes, warnings)
                ));

        // 시즌별 (ΣS*, G)를 묶어 최신 시즌이 앞에 오도록 정렬한다.
        List<SeasonAdjustedScoreSummary> adjustedStatScores = new ArrayList<>(
                prevSeasons.stream().map(seasonYear -> {
                            Long adjustedSumScoreMilli = adjustedScoreSumMilliMap.get(seasonYear);
                            Integer teamGames = teamGamesMap.get(seasonYear);

                            // 해당 시즌 ΣS* 반환. 출전 수도 분자·분모와 같은 포함 대회 목록에서 센다.
                            List<SeasonCompetitionStats> included = includedStatsMap.get(seasonYear);
                            return new SeasonAdjustedScoreSummary(seasonYear, adjustedSumScoreMilli, teamGames,
                                    appearances(included), included.stream()
                                            .map(SeasonCompetitionStats::leagueId)
                                            .collect(Collectors.toSet()));
                        }).sorted((a, b) ->
                                Integer.compare(b.seasonYear(), a.seasonYear()))
                        .toList());

        return adjustedStatScores;
    }

    /** 포함 대회 조각의 출전 수 합 — E[S]₀ 분자·분모와 같은 선수·소속 구간·대회 범위다. */
    private int appearances(List<SeasonCompetitionStats> includedStats) {
        return includedStats.stream()
                .mapToInt(SeasonCompetitionStats::appearances)
                .sum();
    }

    /**
     * 상장 계산에 쓸 조각만 남긴다 — 분자와 분모가 이 목록 하나를 같이 쓴다.
     * <p>
     * 순서가 계약이다: 국가대표 제외 → 미분류·제외 대회 제외 → 남은 포함 대회에서만 평점 결측 검사.
     * 뒤집으면 제외될 조각의 결측이 상장을 막는다 (케인 프리시즌 조각).
     */
    private List<SeasonCompetitionStats> includedStats(
            List<SeasonCompetitionStats> stats,
            ListingDataProvider listingDataProvider,
            boolean persistMissingTeams,
            int seasonYear,
            Map<Long, CompetitionType> competitionTypes,
            List<AdminPlayerResponse.ListingWarning> warnings) {

        List<SeasonCompetitionStats> included = stats.stream()
                .filter(stat -> !loadTeam(stat.teamId(), listingDataProvider, persistMissingTeams).isNational())
                .filter(stat -> isIncludedCompetition(stat.leagueId(), seasonYear, competitionTypes, warnings))
                .toList();

        if (included.isEmpty()) {
            throw new IllegalStateException("상장 계산에 포함할 대회가 없습니다. season=" + seasonYear);
        }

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
    private Team loadTeam(long teamId, ListingDataProvider listingDataProvider, boolean persistMissingTeams) {
        return teamRepository.findById(teamId)
                .orElseGet(() -> {
                    TeamInfo teamInfo = listingDataProvider.fetchTeam(teamId);

                    Team team = Team.builder()
                            .apiFootballTeamId(teamInfo.apiFootballTeamId())
                            .name(teamInfo.name())
                            .logoImgUrl(teamInfo.logoImgUrl())
                            .national(teamInfo.national())
                            .build();
                    return persistMissingTeams ? teamRepository.save(team) : team;
                });
    }

    /** 분류표를 한 번 조회해 이번 상장·미리보기의 계산 범위를 고정한다. */
    private Map<Long, CompetitionType> loadCompetitionTypes() {
        return classificationRepository.findAll().stream()
                .collect(Collectors.toUnmodifiableMap(
                        classification -> classification.getApiFootballLeagueId(),
                        classification -> classification.getCompetitionType()));
    }

    /** 미분류 대회는 경고를 남기고 제외한다. 명시적 제외 대회에는 미분류 경고를 붙이지 않는다. */
    private boolean isIncludedCompetition(long leagueId, int seasonYear,
                                          Map<Long, CompetitionType> competitionTypes,
                                          List<AdminPlayerResponse.ListingWarning> warnings) {
        CompetitionType type = competitionTypes.get(leagueId);
        if (type == null) {
            AdminPlayerResponse.ListingWarning warning = new AdminPlayerResponse.ListingWarning(
                    seasonYear, leagueId, "분류되지 않은 대회라 상장 계산에서 제외했습니다.");
            if (!warnings.contains(warning)) {
                warnings.add(warning);
            }
            return false;
        }
        return type != CompetitionType.EXCLUDED_FROM_ES0;
    }

    /** 선수 성적·팀 일정에서 모은 경고를 시즌·대회 순서의 불변 목록으로 반환한다. */
    private List<AdminPlayerResponse.ListingWarning> sortedWarnings(
            List<AdminPlayerResponse.ListingWarning> warnings) {
        return warnings.stream().distinct()
                .sorted(Comparator.comparingInt(AdminPlayerResponse.ListingWarning::seasonYear)
                        .thenComparingLong(AdminPlayerResponse.ListingWarning::competitionId))
                .toList();
    }

    /** 포함 대회의 유형 조회. 필터를 통과한 조각만 환산 단계에서 사용한다. */
    private CompetitionType competitionTypeOf(long leagueId, Map<Long, CompetitionType> competitionTypes) {
        return Objects.requireNonNull(competitionTypes.get(leagueId),
                "included competition classification missing. leagueId=" + leagueId);
    }

    /**
     * 한 시즌의 분자 ΣS* — 조각마다 {@code c}를 적용해 더한다 (D41).
     * <p>
     * 국내 컵은 자기 {@code leagueId}가 아니라 <b>같은 팀의 국내 리그</b> 강도를 쓰고,
     * UEFA 대회는 리그 강도를 아예 쓰지 않아서 스냅샷을 조회하지 않는다.
     */
    private long adjustedScoreSumMilli(
            List<SeasonCompetitionStats> includedStats,
            LocalDate strengthAsOfDate,
            Map<Long, CompetitionType> competitionTypes) {

        // 팀 ID → 그 팀의 국내 리그 league.id. 국내 컵 조각이 같은 팀의 리그 강도를 찾을 때 쓴다.
        Map<Long, Long> domesticLeagueIdByTeam = includedStats.stream()
                .filter(stat -> competitionTypeOf(stat.leagueId(), competitionTypes) == CompetitionType.DOMESTIC_LEAGUE)
                .collect(Collectors.toMap(
                        SeasonCompetitionStats::teamId,
                        SeasonCompetitionStats::leagueId,
                        (first, second) -> first));

        return includedStats.stream()
                .mapToLong(stat -> {
                    CompetitionType competitionType = competitionTypeOf(stat.leagueId(), competitionTypes);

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
                        case UEFA_CHAMPIONS_LEAGUE, UEFA_SUPER_CUP, UEFA_EUROPA_LEAGUE, UEFA_CONFERENCE_LEAGUE,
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
                          ListingDataProvider listingDataProvider,
                          Map<Long, CompetitionType> competitionTypes,
                          List<AdminPlayerResponse.ListingWarning> warnings) {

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
        // 이적 기록이 없는데 뛴 팀이 둘 이상이면 어느 기간에 어느 팀이었는지 알 수 없어 실패시킨다.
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
        // 스탯에 나온 팀이 소속 구간 팀 안에 모두 있어야 한다(⊆). 아니면 분모가 틀릴 수 있어 실패시킨다.
        if (!periodTeamIds.containsAll(playedTeamIds)) {
            throw new IllegalStateException("stat teams not covered by affiliation periods. statTeams="
                    + playedTeamIds + " periodTeams=" + periodTeamIds);
        }

        /*
            구간 i의 경기 수를 세서 전부 더한다. 이적이 n건이면 구간은 n+1개다.
            i = 0     : 시즌 시작 ~ 첫 이적 전날, 팀 = 첫 이적의 teams.out (이적이 없으면 뛴 팀 하나)
            i = 1..n  : i번째 이적일 ~ 다음 이적 전날(마지막 구간은 시즌 끝), 팀 = i번째 이적의 teams.in
            이적 당일은 새 팀 소속이라 이전 구간을 전날에서 끊는다.
         */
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
                            periodTeamId, seasonYear, from, to, listingDataProvider, competitionTypes, warnings);
                })
                .sum();
    }

    /** 한 소속 구간의 경기 수 — 끝난 경기·구간 안·포함 대회만 센다. */
    private int countFixtures(
            long teamId,
            int seasonYear,
            LocalDate from,
            LocalDate to,
            ListingDataProvider listingDataProvider,
            Map<Long, CompetitionType> competitionTypes,
            List<AdminPlayerResponse.ListingWarning> warnings
    ) {
        Set<String> finished = Set.of("FT", "AET", "PEN");  // 정규·연장·승부차기 종료

        return (int) listingDataProvider.fetchTeamSeasonFixtures(teamId, seasonYear).stream()
                .filter(f -> finished.contains(f.statusShort()))
                .filter(f -> !f.kickoffDate().isBefore(from) && !f.kickoffDate().isAfter(to))
                .filter(f -> isIncludedCompetition(f.leagueId(), seasonYear, competitionTypes, warnings))
                .map(f -> f.externalFixtureId())
                .distinct()
                .count();
    }

}
