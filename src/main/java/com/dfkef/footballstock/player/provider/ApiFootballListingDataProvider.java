package com.dfkef.footballstock.player.provider;

import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballRequestLimitException;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate;
import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.CurrentClubSnapshot;
import com.dfkef.footballstock.player.provider.dto.ListingData.CurrentClubResult;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.domain.CompetitionClassification;
import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import com.dfkef.footballstock.player.service.CurrentClubSelector;
import com.dfkef.footballstock.player.provider.dto.ListingData.PlayerListingInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import com.dfkef.footballstock.player.dto.AdminPlayerResponse;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.time.LocalDate;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * {@link ListingDataProvider}의 API-Football 구현 — 공용 {@code apiFootballRestClient} 사용.
 * <p>
 * {@link ApiFootballPlayerStatsProvider}와 같은 base URL·인증 헤더를 공유하므로
 * {@code APIFootballClientConfig}의 Bean을 그대로 주입받는다.
 * <p>
 * 아직 실측으로 확인하지 못한 것 (문서 주장을 계약으로 굳히지 않는다):
 * <ul>
 *   <li>{@code /fixtures?team&season}의 {@code paging.total} — 팀·시즌이 한 페이지에
 *       다 오는지. 퍼거슨 표본 2건은 {@code total=1}이었지만 전 팀·시즌 보장은 아니다
 *   <li>{@code /leagues?season}이 해당 시즌만 주는지, 전체 {@code seasons[]}를 주는지
 *   <li>무료 티어의 시즌 창이 {@code /players}와 같은지 — {@code /fixtures} 단독 실측이 없다
 * </ul>
 * <p>
 * <b>{@code @Primary}인 이유</b> — 같은 인터페이스를 구현한 {@code ManualPlayerDataProvider}(개발자 모드 수동 상장용)가 있어,
 * 인터페이스 타입으로 주입받을 때 이 클래스가 기본으로 선택되게 한다.
 * <br><b>호출하는 곳</b> — {@code AdminPlayerController}가 이 구현체를 {@code ListingService}의 상장·확인 메서드에 넘긴다.
 */
@Primary
@Component
@RequiredArgsConstructor
@Slf4j
public class ApiFootballListingDataProvider implements ListingDataProvider {

    // 실제로 확인한 같은 구단 관계만 등록한다. 미확인 관계는 이름으로 추측하지 않는다.
    private static final Map<Long, Set<Long>> SAME_CLUB_GROUPS = Map.of();

    private final RestClient apiFootballRestClient;
    private final ApiFootballFixtureProvider fixtureProvider;
    private final CompetitionClassificationRepository competitionClassificationRepository;
    private final LeagueStrengthSnapshotRepository leagueStrengthSnapshotRepository;
    private final CurrentClubSelector currentClubSelector;
    private final Clock clock;

    @Override
    public String providerKey() {
        return "API_FOOTBALL";
    }

    /**
     * {@inheritDoc}
     * <p>
     * <b>흐름</b> — {@code /players/seasons}로 스탯이 있는 시즌 목록을 받아 가장 최근 시즌을 고르고,
     * {@code /players?id&season} 응답에서 이름·사진을 읽고, 현재 클럽은 {@link #fetchCurrentClub}로 확인한다.
     * 이름은 {@code firstname}과 {@code lastname}을 조합하고, 둘 다 없을 때만 {@code name}을 사용한다.
     */
    @Override
    public PlayerListingInfo fetchPlayerListingInfo(long externalPlayerId) {
        return fetchPlayerListingInfo(externalPlayerId, null);
    }

    /**
     * 자동 판정 또는 관리자 선택으로 확인한 현재 팀의 표시 정보를 반환한다. 저장 없이 매번 후보를 재검증한다.
     *
     * <p><b>흐름</b>
     * <ol>
     *   <li>이번 판정에 쓸 Opta 묶음을 고정하고, 가장 최근 시즌의 선수 정보(이름·사진·포지션)를 읽는다.</li>
     *   <li>{@link #inspectCurrentClub}로 현재 클럽 후보를 검증한다.</li>
     *   <li>{@code selectedTeamId}가 있으면 그 팀이 검증된 후보인지 확인하고, 없으면 자동 판정 결과를 쓴다.</li>
     * </ol>
     *
     * <p><b>호출하는 곳</b>: {@code ListingService}의 프로필 조회·미리보기·상장·현재 클럽 변경.
     * 선택이 없으면 위의 {@link #fetchPlayerListingInfo(long)}를 거쳐 들어온다.
     */
    @Override
    public PlayerListingInfo fetchPlayerListingInfo(long externalPlayerId, Long selectedTeamId) {
        // 후보 조회 전에 지원 목록과 순위 기준일을 이번 판정에 고정한다.
        CurrentClubSnapshot currentClubSnapshot = loadCurrentClubSnapshot();
        int latestSeason = fetch("/players/seasons?player={player}", externalPlayerId)
                .path("response").valueStream()
                .mapToInt(JsonNode::asInt)
                .max()
                .orElseThrow(() -> new IllegalStateException(
                        "player season not found. playerId=" + externalPlayerId));

        JsonNode playerResponse = fetch(
                "/players?id={id}&season={season}", externalPlayerId, latestSeason)
                .path("response").path(0);
        JsonNode player = playerResponse.path("player");
        JsonNode statistics = playerResponse.path("statistics");

        if (player.isEmpty()) {
            throw new IllegalStateException(
                    "API-Football returned no player. playerId=" + externalPlayerId);
        }

        // 축약된 name 대신 이름과 성을 조합한다. 한쪽이 없어도 불필요한 공백을 남기지 않는다.
        String firstname = player.path("firstname").asString("").strip();
        String lastname = player.path("lastname").asString("").strip();
        String playerName = (firstname + " " + lastname).strip();
        if (playerName.isEmpty()) {
            playerName = player.path("name").asString();
        }

        /*
            현재 지원 정규리그로 소속을 확인한다. 시즌 통계의 순서로 소속을 정하지 않는다.
            관리자가 고른 팀이 있어도 이번에 검증한 후보 안에 있을 때만 쓴다
         */
        Map<Long, List<Long>> currentLeagueIdsByTeam = new LinkedHashMap<>();
        CurrentClubResult result = inspectCurrentClub(externalPlayerId, currentClubSnapshot,
                currentLeagueIdsByTeam, new LinkedHashMap<>());
        TeamCandidate currentTeam = selectCurrentTeam(result, selectedTeamId, externalPlayerId);

        // 후보 명단에 포지션이 없으면 최근 시즌 통계에서 같은 팀의 포지션을 찾는다.
        String position = currentTeam.position();
        if (position == null || position.isBlank()) {
            position = statistics.valueStream()
                    .filter(stat -> stat.path("team").path("id").asLong() == currentTeam.externalTeamId())
                    .map(stat -> stat.path("games").path("position").asString(""))
                    .filter(value -> !value.isBlank())
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "Current club position not found. playerId=" + externalPlayerId));
        }

        return new PlayerListingInfo(
                externalPlayerId,
                playerName,
                currentTeam.photoUrl() == null || currentTeam.photoUrl().isBlank()
                        ? player.path("photo").asString() : currentTeam.photoUrl(),
                currentTeam.teamName(),
                position,
                currentTeam.externalTeamId(),
                resolveCurrentLeagueId(currentTeam.externalTeamId(), currentClubSnapshot, currentLeagueIdsByTeam));
    }

    /**
     * 관리자 후보 API에서 호출한다. 자동 미확정은 후보와 이적을 반환하고, 조회 실패는 그대로 전달한다.
     *
     * <p><b>호출하는 곳</b>: {@code AdminPlayerController.getCurrentClubCandidates}
     * ({@code GET /api/admin/players/current-club-candidates}).
     *
     * @param externalPlayerId 외부 선수 ID
     * @return 검증된 후보·자동 선택·이번 판정에 조회한 이적 목록
     */
    public AdminPlayerResponse.CurrentClubCandidates fetchCurrentClubCandidates(long externalPlayerId) {
        /*
            1단계: 상장·동기화와 같은 판정({@code inspectCurrentClub})으로 후보와 자동 선택을 구한다
         */
        CurrentClubSnapshot snapshot = loadCurrentClubSnapshot();
        Map<Long, List<Long>> currentLeagueIdsByTeam = new LinkedHashMap<>();
        CurrentClubResult result = inspectCurrentClub(externalPlayerId, snapshot,
                currentLeagueIdsByTeam, new LinkedHashMap<>());

        /*
            2단계: 후보마다 참가 대회 중 이번 Opta 묶음의 지원 정규리그만 골라 응답 형태로 바꾼다
         */
        List<AdminPlayerResponse.CurrentClubCandidate> candidates = result.candidates().stream()
                .map(candidate -> new AdminPlayerResponse.CurrentClubCandidate(
                        candidate.externalTeamId(),
                        candidate.teamName(),
                        candidate.position(),
                        candidate.photoUrl(),
                        currentLeagueIdsByTeam.get(candidate.externalTeamId()).stream()
                                .filter(snapshot.supportedLeagueRanks()::containsKey)
                                .distinct()
                                .sorted()
                                .toList()))
                .toList();

        /*
            3단계: 자동으로 확정했으면 그 팀 ID를, 못 했으면 null과 관리자 선택 필요 표시를 담는다
         */
        log.info("Current club candidates checked. playerId={}, selectedTeamId={}, candidateCount={}, transferCount={}",
                externalPlayerId,
                result.selectedTeam() == null ? null : result.selectedTeam().externalTeamId(),
                candidates.size(),
                result.transfers().size());

        return new AdminPlayerResponse.CurrentClubCandidates(
                externalPlayerId,
                result.selectedTeam() == null ? null : result.selectedTeam().externalTeamId(),
                result.selectedTeam() == null,
                candidates,
                result.transfers());
    }

    /**
     * 소속 확인에서 이미 받은 참가 대회 중 현재 지원 정규리그를 하나로 확인한다.
     * 상장과 동기화가 같은 자료를 재사용하며 추가 API 조회는 하지 않는다.
     *
     * @param externalTeamId 확정한 팀의 외부 번호
     * @param snapshot 이번 판정의 지원 정규리그 목록
     * @param currentLeagueIdsByTeam 이번 판정에서 받은 팀별 참가 대회
     * @return 유일한 정규리그 번호. 없거나 여러 개면 null
     */
    public Long resolveCurrentLeagueId(long externalTeamId, CurrentClubSnapshot snapshot,
                                      Map<Long, List<Long>> currentLeagueIdsByTeam) {
        List<Long> leagueIds = currentLeagueIdsByTeam.getOrDefault(externalTeamId, List.of()).stream()
                .filter(snapshot.supportedLeagueRanks()::containsKey)
                .distinct()
                .toList();
        return leagueIds.size() == 1 ? leagueIds.getFirst() : null;
    }

    /**
     * 선수의 소속 후보를 조회하고 팀 카탈로그의 국가대표 여부로 클럽만 남긴다.
     * <p>
     * <b>호출하는 곳</b> — {@link #fetchCurrentClub}의 후보 조회 단계.
     * 팀 번호는 호출 안에서 중복 제거한다. 팀 판별 실패는 빈 후보나 클럽으로 바꾸지 않는다.
     *
     * @param externalPlayerId API-Football 선수 번호
     * @return 국가대표를 제외한 클럽 후보의 불변 목록
     */
    public List<TeamCandidate> fetchClubTeams(long externalPlayerId) {
        List<TeamCandidate> candidateList = fixtureProvider.fetchCandidateTeams(externalPlayerId);
        Set<Long> checkedTeamIds = new HashSet<>();
        List<TeamCandidate> clubTeams = new ArrayList<>();
        for (TeamCandidate candidate : candidateList) {
            if (!checkedTeamIds.add(candidate.externalTeamId())) {
                continue;
            }
            TeamInfo teamInfo = fetchTeam(candidate.externalTeamId());
            if (!teamInfo.national()) {
                clubTeams.add(candidate);
            } else {
                log.info("Current club candidate excluded: national team. playerId={}, teamId={}",
                        externalPlayerId, candidate.externalTeamId());
            }
        }
        return List.copyOf(clubTeams);
    }

    /**
     * 현재 소속 판정에 사용할 최신 OPTA 묶음과 DOMESTIC_LEAGUE 교집합을 한 번 읽는다.
     * 프로필 조회와 동기화 회차 시작에서 호출하며 이전 묶음으로 누락을 보완하지 않는다.
     *
     * @return 기준일과 지원 정규리그 순위의 불변 자료
     */
    public CurrentClubSnapshot loadCurrentClubSnapshot() {
        LocalDate sourceAsOfDate = leagueStrengthSnapshotRepository.findLatestSourceAsOfDate("OPTA")
                .orElseThrow(() -> new IllegalStateException("Current club catalog is not ready: OPTA snapshot missing"));
        List<CompetitionClassification> classifications = competitionClassificationRepository.findAll();
        Set<Long> domesticLeagueIds = new HashSet<>();
        for (CompetitionClassification classification : classifications) {
            if (classification.getCompetitionType() == CompetitionType.DOMESTIC_LEAGUE) {
                domesticLeagueIds.add(classification.getApiFootballLeagueId());
            }
        }

        List<LeagueStrengthSnapshot> strengthSnapshots = leagueStrengthSnapshotRepository
                .findAllBySourceAndSourceAsOfDate("OPTA", sourceAsOfDate);
        Map<Long, Integer> supportedLeagueRanks = new LinkedHashMap<>();
        for (LeagueStrengthSnapshot snapshot : strengthSnapshots) {
            if (domesticLeagueIds.contains(snapshot.getLeagueId())) {
                supportedLeagueRanks.put(snapshot.getLeagueId(), snapshot.getLeagueRank());
            }
        }
        if (supportedLeagueRanks.isEmpty()) {
            throw new IllegalStateException(
                    "Current club catalog is not ready: no supported domestic leagues. asOfDate=" + sourceAsOfDate);
        }
        return new CurrentClubSnapshot(sourceAsOfDate, supportedLeagueRanks);
    }

    /**
     * 현재 시즌 참가 대회를 읽는다. 정상 빈 목록과 필수 자료가 빠진 응답을 구분한다.
     *
     * @param externalTeamId API-Football 팀 번호
     * @return 현재 참가 대회 ID의 중복 없는 불변 목록
     */
    public List<Long> fetchCurrentLeagueIds(long externalTeamId) {
        JsonNode response = fetch("/leagues?team={team}&current=true", externalTeamId).path("response");
        if (!response.isArray()) {
            throw new IllegalStateException("Current league response is missing. teamId=" + externalTeamId);
        }
        Set<Long> leagueIds = new LinkedHashSet<>();
        for (JsonNode item : response) {
            JsonNode leagueId = item.path("league").path("id");
            JsonNode seasons = item.path("seasons");
            if (!leagueId.isIntegralNumber() || leagueId.asLong() <= 0 || !seasons.isArray()) {
                throw new IllegalStateException("Current league information is incomplete. teamId=" + externalTeamId);
            }
            boolean hasCurrentSeason = false;
            for (JsonNode season : seasons) {
                JsonNode current = season.path("current");
                if (!current.isBoolean()) {
                    throw new IllegalStateException("Current season flag is missing. teamId=" + externalTeamId);
                }
                if (current.asBoolean()) {
                    JsonNode year = season.path("year");
                    if (!year.isIntegralNumber() || year.asInt() <= 0) {
                        throw new IllegalStateException("Current season year is missing. teamId=" + externalTeamId);
                    }
                    hasCurrentSeason = true;
                }
            }
            if (!hasCurrentSeason) {
                throw new IllegalStateException("Current season is missing. teamId=" + externalTeamId);
            }
            leagueIds.add(leagueId.asLong());
        }
        return List.copyOf(leagueIds);
    }

    /**
     * 한 선수의 현재 클럽을 같은 회차의 지원 목록으로 확정한다.
     * <p>
     * {@code fetchPlayerListingInfo}와 {@code APIbasedSyncService.synchronize}가 호출한다.
     * 팀별 현재 참가 대회 Map은 호출자가 회차 안에서만 보관한다. 조회 실패는 빈 목록으로 저장하지 않는다.
     *
     * @param externalPlayerId API-Football 선수 번호
     * @param snapshot 이번 회차의 Opta 기준일과 지원 정규리그 순위
     * @param currentLeagueIdsByTeam 같은 회차에서 재사용할 팀별 현재 참가 대회
     * @return 확정한 후보. 미확정 또는 조회 실패는 기존 예외로 전달한다
     */
    public TeamCandidate fetchCurrentClub(
            long externalPlayerId,
            CurrentClubSnapshot snapshot,
            Map<Long, List<Long>> currentLeagueIdsByTeam
    ) {
        return fetchCurrentClub(externalPlayerId, snapshot, currentLeagueIdsByTeam, new LinkedHashMap<>(), null);
    }

    /**
     * 동기화 회차의 리그·명단 조회를 재사용한다. 기존 팀은 자동 미확정인 경우에만 유효 후보와 대조한다.
     *
     * <p><b>호출하는 곳</b>: {@code APIbasedSyncService.synchronize} 2단계, 위의 3인자 {@code fetchCurrentClub}.
     *
     * @param externalPlayerId 외부 선수 ID
     * @param snapshot 이번 회차 지원 정규리그·Opta 순위
     * @param currentLeagueIdsByTeam 회차 안에서만 재사용하는 참가 대회
     * @param squadPlayerIdsByTeam 회차 안에서만 재사용하는 현재 팀 명단
     * @param existingTeamId 동기화 시작에 읽은 기존 소속. 상장 전에는 null
     * @return 자동 확정한 후보 또는 조회 성공 후 확인된 기존 후보
     */
    public TeamCandidate fetchCurrentClub(long externalPlayerId, CurrentClubSnapshot snapshot,
            Map<Long, List<Long>> currentLeagueIdsByTeam, Map<Long, Set<Long>> squadPlayerIdsByTeam,
            Long existingTeamId) {
        CurrentClubResult result = inspectCurrentClub(externalPlayerId, snapshot,
                currentLeagueIdsByTeam, squadPlayerIdsByTeam);
        // 조회가 모두 성공해도 자동 미확정이면 검증된 기존 소속만 유지한다. 명확한 새 이적이 항상 우선이다.
        if (result.selectedTeam() == null && existingTeamId != null) {
            TeamCandidate existingTeam = result.candidates().stream()
                    .filter(candidate -> candidate.externalTeamId() == existingTeamId)
                    .findFirst().orElse(null);
            if (existingTeam != null) {
                log.info("Current club remains verified existing candidate. playerId={}, teamId={}",
                        externalPlayerId, existingTeamId);
                return existingTeam;
            }
        }
        return selectCurrentTeam(result, null, externalPlayerId);
    }

    /**
     * 후보·현재 명단을 한 번 조회하고 같은 구단 Opta, 다른 구단 이적 순으로 판단한다.
     * 프로필과 관리자 후보 응답이 같은 결과를 재사용하며 미확정을 빈 성공으로 바꾸지 않는다.
     *
     * <p><b>판정 순서</b>
     * <ol>
     *   <li>선수 명단({@code /players/squads?player})의 클럽 후보마다 현재 참가 대회를 조회하고, 지원 정규리그가 있는 후보만 남긴다.</li>
     *   <li>후보가 둘 이상이면 각 팀의 현재 명단({@code /players/squads?team})에 이 선수가 있는 후보만 남긴다.</li>
     *   <li>남은 후보가 같은 구단 묶음이면 Opta 순위로 고른다.</li>
     *   <li>다른 구단끼리 겹치면 이적 기록의 가장 최근 이동으로 고른다. 못 고르면 {@code selectedTeam}은 null이다.</li>
     * </ol>
     *
     * <p><b>호출하는 곳</b>: {@link #fetchPlayerListingInfo(long, Long)}, {@link #fetchCurrentClubCandidates},
     * 5인자 {@code fetchCurrentClub}.
     */
    private CurrentClubResult inspectCurrentClub(long externalPlayerId, CurrentClubSnapshot snapshot,
            Map<Long, List<Long>> currentLeagueIdsByTeam, Map<Long, Set<Long>> squadPlayerIdsByTeam) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);

        /*
            1단계: 참가 리그를 모든 후보에 확인한다. 한 후보 조회 실패를 다른 후보 확정으로 우회하지 않는다
         */
        List<TeamCandidate> candidates = fetchClubTeams(externalPlayerId);
        for (TeamCandidate candidate : candidates) {
            List<Long> leagueIds = currentLeagueIdsByTeam.computeIfAbsent(
                    candidate.externalTeamId(), this::fetchCurrentLeagueIds);
            log.info("Current club candidate leagues. playerId={}, teamId={}, leagueIds={}, asOfDate={}",
                    externalPlayerId, candidate.externalTeamId(), leagueIds, snapshot.sourceAsOfDate());
        }
        log.info("Current club inputs. playerId={}, candidates={}, asOfDate={}",
                externalPlayerId, candidates.stream().map(TeamCandidate::externalTeamId).toList(),
                snapshot.sourceAsOfDate());
        candidates = currentClubSelector.filterSupportedCandidates(
                candidates, currentLeagueIdsByTeam, snapshot.supportedLeagueRanks());

        /*
            2단계: 복수 후보만 현재 팀 명단으로 교차 확인한다. 정상 미포함과 조회 실패는 구분한다
         */
        if (candidates.size() > 1) {
            List<TeamCandidate> registeredCandidates = new ArrayList<>();
            for (TeamCandidate candidate : candidates) {
                Set<Long> playerIds = squadPlayerIdsByTeam.computeIfAbsent(
                        candidate.externalTeamId(), this::fetchCurrentSquadPlayerIds);
                if (playerIds.contains(externalPlayerId)) {
                    registeredCandidates.add(candidate);
                } else {
                    log.info("Current club candidate excluded: not in current squad. playerId={}, teamId={}",
                            externalPlayerId, candidate.externalTeamId());
                }
            }
            candidates = List.copyOf(registeredCandidates);
        }

        /*
            3단계: 같은 구단의 Opta 비교가 먼저다. 순위 오류·동률을 다른 구단 충돌로 취급하지 않는다.
                  다른 구단끼리 겹칠 때만 이적 기록을 조회해 가장 최근 이동으로 고른다
         */
        TeamCandidate selectedTeam = currentClubSelector.selectConfirmedClub(
                candidates, currentLeagueIdsByTeam, snapshot.supportedLeagueRanks(), SAME_CLUB_GROUPS);
        List<TransferRecord> transfers = List.of();
        if (currentClubSelector.requiresTransferCheck(candidates, SAME_CLUB_GROUPS)) {
            transfers = fetchTransfers(externalPlayerId);
            selectedTeam = currentClubSelector.selectByTransfers(candidates, transfers, today);
        }
        log.info("Current club result. playerId={}, teamId={}, candidates={}, asOfDate={}",
                externalPlayerId, selectedTeam == null ? null : selectedTeam.externalTeamId(),
                candidates.stream().map(TeamCandidate::externalTeamId).toList(), snapshot.sourceAsOfDate());
        return new CurrentClubResult(candidates, selectedTeam, transfers);
    }

    /**
     * 팀 기준 현재 명단을 조회한다. 빈 응답은 정상 미포함이며 잘못된 팀·명단·선수 번호는 실패다.
     * <p><b>호출하는 곳</b>: {@link #inspectCurrentClub} 2단계. 같은 회차에서는 {@code squadPlayerIdsByTeam}에 담아 다시 부르지 않는다.
     */
    private Set<Long> fetchCurrentSquadPlayerIds(long externalTeamId) {
        // 응답 배열 자체가 없으면 실패, 빈 배열이면 이 팀 명단에 아무도 없는 정상 응답이다.
        JsonNode response = fetch("/players/squads?team={team}", externalTeamId).path("response");
        if (!response.isArray()) {
            throw new IllegalStateException("Current squad response is missing. teamId=" + externalTeamId);
        }
        if (response.isEmpty()) {
            log.debug("Current squad is empty. teamId={}", externalTeamId);
            return Set.of();
        }

        // 요청한 팀의 명단 하나만 왔는지 확인한다. 다른 팀 명단을 섞어 읽지 않는다.
        JsonNode squad = response.path(0);
        JsonNode teamId = squad.path("team").path("id");
        if (response.size() != 1
                || !teamId.isIntegralNumber()
                || teamId.asLong() != externalTeamId
                || !squad.path("players").isArray()) {
            throw new IllegalStateException("Current squad information is incomplete. teamId=" + externalTeamId);
        }

        // 선수 번호가 하나라도 잘못되면 명단 전체를 믿지 않는다.
        Set<Long> playerIds = new LinkedHashSet<>();
        for (JsonNode player : squad.path("players")) {
            JsonNode id = player.path("id");
            if (!id.isIntegralNumber() || id.asLong() <= 0) {
                throw new IllegalStateException("Current squad player ID is invalid. teamId=" + externalTeamId);
            }
            playerIds.add(id.asLong());
        }
        log.debug("Current squad loaded. teamId={}, playerCount={}", externalTeamId, playerIds.size());
        return Set.copyOf(playerIds);
    }

    /**
     * {@inheritDoc}
     * <p>
     * {@code GET /teams?id={id}} → {@code response[0].team}에서 {@code id}·{@code name}·
     * {@code logo}·{@code national}을 뽑는다. 창단연도·경기장은 사용하지 않는다.
     * <p>
     * 빈 응답을 그냥 매핑하면 {@code national=false}인 유령 팀이 카탈로그에 저장되므로 실패시킨다.
     */
    @Override
    public TeamInfo fetchTeam(long apiFootballTeamId) {
        JsonNode team = fetch("/teams?id={id}", apiFootballTeamId)
                .path("response").path(0).path("team");

        if (team.isEmpty() || team.path("id").asLong() != apiFootballTeamId
                || !team.path("national").isBoolean()) {
            throw new IllegalStateException(
                    "API-Football returned incomplete team information. teamId=" + apiFootballTeamId);
        }

        return new TeamInfo(
                team.path("id").asLong(),
                team.path("name").asString(),
                team.path("logo").asString(),
                team.path("national").asBoolean());
    }

    /**
     * {@inheritDoc}
     * <p>
     * {@code GET /transfers?player={id}} → {@code response[0].transfers[]}.
     * {@code date}·{@code teams.out.id}·{@code teams.in.id}는 소속 판단에 쓰고, {@code type}은 표시용으로 보존한다.
     * 날짜 오름차순으로 정렬해 반환한다 — 응답 순서를 신뢰하지 않는다.
     * 같은 날짜·출발·도착의 중복은 합치며, 불완전 행은 유일한 정상 이동과 대응할 때만 중복으로 제외한다.
     */
    @Override
    public List<TransferRecord> fetchTransfers(long apiFootballPlayerId) {
        /*
            1단계: 응답 봉투를 확인한다. 빈 배열은 이적 없음, 선수 하나의 transfers 배열이 아니면 실패다
         */
        JsonNode response = fetch("/transfers?player={player}", apiFootballPlayerId).path("response");
        if (!response.isArray()
                || (!response.isEmpty()
                        && (response.size() != 1 || !response.path(0).path("transfers").isArray()))) {
            throw new IllegalStateException("Transfer response is incomplete. playerId=" + apiFootballPlayerId);
        }

        /*
            2단계: 정상 이동을 먼저 준비하고 같은 날짜·출발·도착의 중복만 합친다
         */
        List<JsonNode> rows = response.path(0).path("transfers").valueStream().toList();
        List<TransferRecord> transfers = new ArrayList<>();
        for (JsonNode row : rows) {
            if (row.path("teams").path("out").path("id").isIntegralNumber()
                    && row.path("teams").path("in").path("id").isIntegralNumber()) {
                TransferRecord transfer = readTransferRecord(row, apiFootballPlayerId);
                boolean duplicate = transfers.stream().anyMatch(existing ->
                        existing.date().equals(transfer.date())
                                && existing.teamOutId() == transfer.teamOutId()
                                && existing.teamInId() == transfer.teamInId());
                if (!duplicate) {
                    transfers.add(transfer);
                }
            }
        }

        /*
            3단계: 불완전 행은 같은 날짜·알려진 팀에 대응하는 정상 이동이 하나일 때만 중복으로 처리한다
         */
        for (JsonNode row : rows) {
            JsonNode teamOutId = row.path("teams").path("out").path("id");
            JsonNode teamInId = row.path("teams").path("in").path("id");
            if (!teamOutId.isIntegralNumber() || !teamInId.isIntegralNumber()) {
                validateIncompleteTransfer(row, transfers, apiFootballPlayerId);
            }
        }

        log.debug("API-Football transfers loaded. playerId={}, rowCount={}, transferCount={}",
                apiFootballPlayerId, rows.size(), transfers.size());
        return transfers.stream()
                .sorted(Comparator.comparing(TransferRecord::date))
                .toList();
    }

    /**
     * {@inheritDoc}
     * <p>
     * {@code GET /fixtures?team={id}&season={year}}. {@code status}·날짜 파라미터를 걸지 않고
     * 전부 받아 {@link TeamSeasonFixture}로 정규화한다. 필터는 호출부가 메모리에서 한다.
     */
    @Override
    public List<TeamSeasonFixture> fetchTeamSeasonFixtures(long apiFootballTeamId, int seasonYear) {
        JsonNode responseBody =
                fetch("/fixtures?team={team}&season={season}", apiFootballTeamId, seasonYear);

        // ponytail: 첫 페이지만 읽는다. 조용히 잘리면 분모 G가 틀린 채 E[S]₀·D로 영구 동결되므로
        // 2페이지가 실제로 관측되면 그때 paging.current < paging.total 순회를 넣는다
        int totalPages = responseBody.path("paging").path("total").asInt();
        if (totalPages > 1) {
            throw new IllegalStateException(
                    "API-Football fixtures response is paged. teamId=" + apiFootballTeamId
                            + " season=" + seasonYear + " pages=" + totalPages);
        }

        return responseBody.path("response").values().parallelStream()
                .map(node -> new TeamSeasonFixture(
                        node.path("fixture").path("id").asLong(),
                        OffsetDateTime.parse(node.path("fixture").path("date").asString()).toLocalDate(),
                        node.path("league").path("id").asLong(),
                        node.path("fixture").path("status").path("short").asString()))
                .toList();
    }

    /**
     * {@inheritDoc}
     * <p>
     * {@code GET /leagues?season={year}} → 각 {@code response[]}의 {@code seasons[]}에서
     * <b>{@code year == seasonYear}인 원소를 직접 골라</b> {@code start}·{@code end}를 취한다.
     * 배열의 첫 원소를 쓰지 않으므로 API가 해당 시즌만 주든 전체 시즌을 주든 같게 동작한다.
     */
    @Override
    public List<CompetitionCalendar> fetchSeasonCalendar(int seasonYear) {
        return fetch("/leagues?season={season}", seasonYear)
                .path("response").values().parallelStream()
                .flatMap(node -> node.path("seasons").valueStream()
                        .filter(season -> season.path("year").asInt() == seasonYear)
                        .map(season -> new CompetitionCalendar(
                                node.path("league").path("id").asLong(),
                                LocalDate.parse(season.path("start").asString()),
                                LocalDate.parse(season.path("end").asString()))))
                .toList();
    }


    /*
        PRIVATE
     */

    /**
     * 자동 결과와 관리자 선택 모두 같은 검증된 후보만 사용한다. 조회 오류를 선택으로 우회하지 않는다.
     * <p><b>호출하는 곳</b>: {@link #fetchPlayerListingInfo(long, Long)}, 5인자 {@code fetchCurrentClub}.
     */
    private TeamCandidate selectCurrentTeam(CurrentClubResult result, Long selectedTeamId, long externalPlayerId) {
        // 관리자가 고른 팀은 이번에 검증한 후보 안에 있어야 한다. 없으면 400으로 거절한다.
        if (selectedTeamId != null) {
            log.info("Current club selected by administrator. playerId={}, teamId={}, candidates={}",
                    externalPlayerId,
                    selectedTeamId,
                    result.candidates().stream().map(TeamCandidate::externalTeamId).toList());
            return result.candidates().stream()
                    .filter(candidate -> candidate.externalTeamId() == selectedTeamId)
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CURRENT_CLUB));
        }

        // 자동 판정이 못 고른 경우는 관리자 선택이 필요하다는 뜻이라 실패로 넘긴다.
        if (result.selectedTeam() == null) {
            log.warn("Current club unresolved. playerId={}, candidates={}, transferCount={}",
                    externalPlayerId,
                    result.candidates().stream().map(TeamCandidate::externalTeamId).toList(),
                    result.transfers().size());
            throw new IllegalStateException("Current club unresolved. playerId=" + externalPlayerId);
        }
        return result.selectedTeam();
    }

    /**
     * 누락된 팀 ID를 0으로 만들지 않는다. 원문에 명시된 0은 보존하되 자동 소속 선택에는 사용하지 않는다.
     * <p><b>호출하는 곳</b>: {@link #fetchTransfers} 2단계(두 팀 ID가 모두 숫자인 행만).
     */
    private TransferRecord readTransferRecord(JsonNode node, long externalPlayerId) {
        // 두 팀 ID와 날짜가 모두 있어야 이동 하나로 인정한다.
        JsonNode teamOutId = node.path("teams").path("out").path("id");
        JsonNode teamInId = node.path("teams").path("in").path("id");
        if (!teamOutId.isIntegralNumber()
                || !teamInId.isIntegralNumber()
                || !node.path("date").isString()
                || node.path("date").asString().isBlank()) {
            throw new IllegalStateException("Transfer information is incomplete. playerId=" + externalPlayerId);
        }

        // type(Loan·N/A 등)은 판정에 쓰지 않고 표시용으로만 담는다.
        return new TransferRecord(
                LocalDate.parse(node.path("date").asString()),
                teamOutId.asLong(),
                teamInId.asLong(),
                node.path("type").asString(null));
    }

    /**
     * 호출과 응답 봉투 검사 — 조회들이 같은 방식으로 실패하게 한 곳에 모았다.
     * <p>
     * 2xx가 아니거나, 본문이 비었거나, {@code errors}에 무엇이 들어 있으면(일일 한도 초과 등) 예외를 던진다.
     * 재시도는 하지 않는다 — 상장은 관리자가 결과를 보고 다시 요청하는 흐름이다.
     */
    private JsonNode fetch(String uri, Object... uriVariables) {
        JsonNode responseBody = apiFootballRestClient.get()
                .uri(uri, uriVariables)
                .retrieve()
                .onStatus(status -> !status.is2xxSuccessful(),
                        (request, response) -> {
                            throw new IllegalStateException(
                                    "API-Football request failed with status: " + response.getStatusCode());
                        })
                .body(JsonNode.class);

        if (responseBody == null || responseBody.isEmpty()) {
            throw new IllegalStateException("No response from API-FOOTBALL.");
        }

        // 소속 동기화의 팀 확인 요청도 기존 일일 한도 중지 경로로 전달한다.
        if (!responseBody.path("errors").path("requests").isMissingNode()
                && !responseBody.path("errors").path("requests").isNull()) {
            throw new ApiFootballRequestLimitException(
                    "API-Football returned request limit: " + responseBody.path("errors").path("requests"));
        }
        if (!responseBody.path("errors").isEmpty()) {
            throw new IllegalStateException(
                    "API-Football returned errors: " + responseBody.path("errors"));
        }

        log.debug("API-Football listing data received. uri={}", uri);
        return responseBody;
    }

    /**
     * 불완전 이동은 날짜와 알려진 팀 ID로 유일한 정상 이동에 대응해야 한다. 팀명·다른 날짜로 추측하지 않는다.
     *
     * <p><b>예시</b>: 2024-07-01에 {@code out=33, in=null}인 행이 있고, 같은 날 {@code out=33, in=50}인 정상 이동이
     * 하나 있으면 같은 이동의 중복으로 보고 넘어간다. 대응하는 정상 이동이 없거나 둘 이상이면 실패다.
     *
     * <p><b>호출하는 곳</b>: {@link #fetchTransfers} 3단계.
     */
    private void validateIncompleteTransfer(JsonNode node, List<TransferRecord> transfers, long externalPlayerId) {
        /*
            1단계: 한쪽 팀 ID만 비어 있어야 한다. 있는 쪽은 숫자여야 하고, 날짜도 있어야 한다
         */
        JsonNode teamOutId = node.path("teams").path("out").path("id");
        JsonNode teamInId = node.path("teams").path("in").path("id");
        boolean missingOut = teamOutId.isMissingNode() || teamOutId.isNull();
        boolean missingIn = teamInId.isMissingNode() || teamInId.isNull();
        if ((!missingOut && !teamOutId.isIntegralNumber())
                || (!missingIn && !teamInId.isIntegralNumber())
                || (missingOut && missingIn)
                || !node.path("date").isString()
                || node.path("date").asString().isBlank()) {
            throw new IllegalStateException("Transfer information is incomplete. playerId=" + externalPlayerId);
        }

        /*
            2단계: 같은 날짜에 알려진 팀 ID가 일치하는 정상 이동이 정확히 하나인지 센다
         */
        LocalDate date = LocalDate.parse(node.path("date").asString());
        long matches = transfers.stream()
                .filter(transfer -> transfer.date().equals(date)
                        && (missingOut || transfer.teamOutId() == teamOutId.asLong())
                        && (missingIn || transfer.teamInId() == teamInId.asLong()))
                .count();
        if (matches != 1) {
            log.warn("Incomplete transfer row cannot be matched. playerId={}, date={}, missingOut={}, missingIn={}, matchCount={}",
                    externalPlayerId, date, missingOut, missingIn, matches);
            throw new IllegalStateException("Transfer information is incomplete or conflicting. playerId=" + externalPlayerId);
        }
        log.debug("Incomplete transfer row treated as duplicate. playerId={}, date={}", externalPlayerId, date);
    }
}
