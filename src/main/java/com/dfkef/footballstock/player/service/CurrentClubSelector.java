package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import lombok.extern.slf4j.Slf4j;

/**
 * 현재 지원 정규리그에 참가하는 소속 후보를 선택한다. 외부 조회와 저장은 하지 않는다.
 * <p>
 * {@code ApiFootballListingDataProvider.fetchCurrentClub}이 확인한 후보와 리그 자료를 전달한다.
 * 같은 구단 Opta 비교를 먼저 하고 다른 구단 충돌에서만 이적을 확인한다. 후보 순서는 근거가 아니다.
 */
@Component
@Slf4j
public class CurrentClubSelector {

    /**
     * 현재 참가 대회와 지원 정규리그가 겹치는 후보 중 소속을 확정한다.
     *
     * <p><b>판정 순서</b>
     * <ol>
     *   <li>지금 지원 정규리그에 참가하는 후보만 남긴다. 없으면 보류한다.</li>
     *   <li>하나만 남으면 그 팀이다.</li>
     *   <li>여럿이면 모두 확인된 같은 구단 묶음일 때만 리그 순위가 가장 높은 팀을 고른다. 순위가 같으면 보류한다.</li>
     * </ol>
     *
     * @param candidates 국가대표를 제외하고 ID 중복을 제거한 후보
     * @param currentLeagueIdsByTeam 후보별 현재 참가 대회 ID
     * @param supportedLeagueRanks 같은 최신 Opta 묶음의 지원 정규리그 ID와 순위
     * @param sameClubGroups 확인된 같은 구단의 팀 ID 묶음
     * @return 확정한 후보. 확정할 수 없으면 예외로 보류 이유를 전달한다
     */
    public TeamCandidate select(
            List<TeamCandidate> candidates,
            Map<Long, List<Long>> currentLeagueIdsByTeam,
            Map<Long, Integer> supportedLeagueRanks,
            Map<Long, Set<Long>> sameClubGroups
    ) {
        /*
            1단계: 모든 후보의 현재 참가 자료를 확인한 뒤 지원 정규리그가 있는 팀만 남긴다
         */
        List<TeamCandidate> supportedCandidates = filterSupportedCandidates(
                candidates, currentLeagueIdsByTeam, supportedLeagueRanks);

        /*
            2단계: 남은 후보가 없으면 보류하고, 하나면 그 팀으로 확정한다
         */
        if (supportedCandidates.isEmpty()) {
            throw new IllegalStateException("Current club has no supported domestic league");
        }
        if (supportedCandidates.size() == 1) {
            return supportedCandidates.getFirst();
        }

        /*
            3단계: 모든 남은 후보가 확인된 한 구단 묶음에 있어야 순위 비교를 한다.
                  리그 순위(숫자가 작을수록 높다)가 가장 높은 팀을 고르고, 1위가 둘 이상이면 보류한다
         */
        requireSameClub(supportedCandidates, sameClubGroups);
        TeamCandidate selectedTeam = selectConfirmedClub(
                supportedCandidates, currentLeagueIdsByTeam, supportedLeagueRanks, sameClubGroups);
        if (selectedTeam == null) {
            throw new IllegalStateException("Current club comparison rank is missing, invalid or tied");
        }
        return selectedTeam;
    }

    /**
     * 참가 대회 자료를 모두 검증하고 지원 정규리그와 겹치는 후보만 반환한다. 공급자와 기존 select가 사용한다.
     * <p><b>호출하는 곳</b>: {@code ApiFootballListingDataProvider.inspectCurrentClub} 1단계, {@link #select} 1단계.
     */
    public List<TeamCandidate> filterSupportedCandidates(List<TeamCandidate> candidates,
            Map<Long, List<Long>> currentLeagueIdsByTeam, Map<Long, Integer> supportedLeagueRanks) {
        return candidates.stream()
                .filter(candidate -> hasSupportedLeague(
                        candidate.externalTeamId(), currentLeagueIdsByTeam, supportedLeagueRanks))
                .toList();
    }

    /**
     * 후보 전체가 같은 구단이 아닐 때만 이적 조회가 필요하다. 순위 오류·동률은 이적 단계로 넘기지 않는다.
     * <p><b>호출하는 곳</b>: {@code ApiFootballListingDataProvider.inspectCurrentClub} 3단계.
     */
    public boolean requiresTransferCheck(List<TeamCandidate> candidates, Map<Long, Set<Long>> sameClubGroups) {
        return candidates.size() > 1 && !isSameClub(candidates, sameClubGroups);
    }

    /**
     * 하나의 후보 또는 확인된 같은 구단을 선택한다. 순위가 불완전하거나 동률이면 null로 관리자 확인을 남긴다.
     *
     * <p><b>예시</b>: 같은 구단 묶음으로 확인된 두 후보가 각각 순위 1·5인 리그에 참가하면 순위 1 쪽을 고른다.
     * 둘 다 순위 1이거나 한쪽 순위가 없으면 null이다.
     *
     * <p><b>호출하는 곳</b>: {@code ApiFootballListingDataProvider.inspectCurrentClub} 3단계, {@link #select} 3단계.
     */
    public TeamCandidate selectConfirmedClub(List<TeamCandidate> candidates,
            Map<Long, List<Long>> currentLeagueIdsByTeam, Map<Long, Integer> supportedLeagueRanks,
            Map<Long, Set<Long>> sameClubGroups) {
        /*
            1단계: 후보가 하나면 그 팀이다. 없거나 같은 구단 묶음이 아니면 여기서는 고르지 않는다
         */
        if (candidates.size() == 1) {
            return candidates.getFirst();
        }
        if (candidates.isEmpty() || !isSameClub(candidates, sameClubGroups)) {
            return null;
        }

        /*
            2단계: 지원 정규리그 순위가 가장 높은(숫자가 작은) 팀을 고른다.
                  순위를 비교할 수 없는 후보가 있거나 1위가 둘 이상이면 null이다
         */

        TeamCandidate selectedTeam = null;
        int bestRank = Integer.MAX_VALUE;
        boolean tied = false;
        for (TeamCandidate candidate : candidates) {
            int rank = minimumSupportedRank(
                    currentLeagueIdsByTeam.get(candidate.externalTeamId()), supportedLeagueRanks);
            if (rank == Integer.MAX_VALUE) {
                return null;
            }
            log.info("Confirmed club candidate rank. teamId={}, rank={}", candidate.externalTeamId(), rank);
            if (selectedTeam == null || rank < bestRank) {
                selectedTeam = candidate;
                bestRank = rank;
                tied = false;
            } else if (rank == bestRank) {
                tied = true;
            }
        }

        return tied ? null : selectedTeam;
    }

    /**
     * 다른 구단 충돌을 도래한 최신 이동으로 해소한다. 같은 날짜의 상충 이동이나 후보 밖 도착 팀은 선택하지 않는다.
     * @param candidates 현재 명단까지 확인한 지원 후보
     * @param transfers 응답 순서와 type에 의존하지 않는 이적 목록
     * @param today 이번 판정에서 고정한 UTC 날짜
     * @return 유일한 최신 이동의 도착 후보. 확정할 수 없으면 null
     */
    public TeamCandidate selectByTransfers(List<TeamCandidate> candidates, List<TransferRecord> transfers,
                                          LocalDate today) {
        /*
            1단계: 오늘까지 일어난 이동 중 가장 최근 날짜를 찾는다. 미래 날짜 이동은 아직 적용하지 않는다
         */
        LocalDate latestDate = transfers.stream()
                .map(TransferRecord::date)
                .filter(date -> !date.isAfter(today))
                .max(Comparator.naturalOrder())
                .orElse(null);
        if (latestDate == null) {
            log.info("Current club transfer check found no past transfer. candidates={}",
                    candidates.stream().map(TeamCandidate::externalTeamId).toList());
            return null;
        }

        /*
            2단계: 그 날짜의 이동이 하나뿐이어야 한다.
                  같은 이동은 원문 type이 달라도 하나다. 최신 이동이 잘못됐다고 과거 기록으로 대신하지 않는다
         */
        List<TransferRecord> latestTransfers = transfers.stream()
                .filter(transfer -> transfer.date().equals(latestDate))
                .map(transfer -> new TransferRecord(transfer.date(), transfer.teamOutId(), transfer.teamInId()))
                .distinct()
                .toList();
        if (latestTransfers.size() != 1) {
            log.info("Current club transfer check found conflicting transfers. date={}, transferCount={}",
                    latestDate, latestTransfers.size());
            return null;
        }

        /*
            3단계: 출발·도착 팀이 모두 있고 서로 달라야 하며, 도착 팀이 후보 안에 있어야 그 팀을 고른다
         */
        TransferRecord latest = latestTransfers.getFirst();
        if (latest.teamOutId() <= 0 || latest.teamInId() <= 0 || latest.teamOutId() == latest.teamInId()) {
            log.info("Current club transfer check found invalid latest transfer. date={}, teamOutId={}, teamInId={}",
                    latest.date(), latest.teamOutId(), latest.teamInId());
            return null;
        }
        log.info("Current club transfer check. date={}, teamInId={}, candidates={}",
                latest.date(), latest.teamInId(), candidates.stream().map(TeamCandidate::externalTeamId).toList());
        return candidates.stream()
                .filter(candidate -> candidate.externalTeamId() == latest.teamInId())
                .findFirst()
                .orElse(null);
    }

    /*
        PRIVATE
     */

    /** 후보 전체가 확인된 같은 구단 묶음 하나에 들어 있지 않으면 보류한다. 이름이 비슷해도 묶지 않는다. */
    private void requireSameClub(List<TeamCandidate> candidates, Map<Long, Set<Long>> sameClubGroups) {
        List<Long> teamIds = candidates.stream().map(TeamCandidate::externalTeamId).toList();
        if (!isSameClub(candidates, sameClubGroups)) {
            throw new IllegalStateException("Current club candidates require confirmed club relationship. teamIds=" + teamIds);
        }
        log.info("Current club comparison uses confirmed club relationship. teamIds={}", teamIds);
    }

    /** 후보 전체가 확인된 같은 구단 묶음 하나에 모두 들어 있는지. 호출: {@link #requireSameClub}, {@link #requiresTransferCheck}, {@link #selectConfirmedClub}. */
    private boolean isSameClub(List<TeamCandidate> candidates, Map<Long, Set<Long>> sameClubGroups) {
        List<Long> teamIds = candidates.stream().map(TeamCandidate::externalTeamId).toList();
        return sameClubGroups.values().stream().anyMatch(group -> group.containsAll(teamIds));
    }

    /** 지원 정규리그 중 가장 작은 순위. 누락·0 이하는 비교 불가 값으로 반환해 자동 선택을 막는다. */
    private int minimumSupportedRank(List<Long> leagueIds, Map<Long, Integer> supportedLeagueRanks) {
        int minimumRank = Integer.MAX_VALUE;
        for (long leagueId : leagueIds) {
            if (!supportedLeagueRanks.containsKey(leagueId)) {
                continue;
            }
            Integer rank = supportedLeagueRanks.get(leagueId);
            if (rank == null || rank <= 0) {
                return Integer.MAX_VALUE;
            }
            minimumRank = Math.min(minimumRank, rank);
        }
        return minimumRank;
    }

    /** 팀의 현재 참가 대회 중 지원 정규리그가 하나라도 있는지. 참가 자료 자체가 없으면 실패한다. */
    private boolean hasSupportedLeague(
            long teamId,
            Map<Long, List<Long>> currentLeagueIdsByTeam,
            Map<Long, Integer> supportedLeagueRanks
    ) {
        List<Long> leagueIds = currentLeagueIdsByTeam.get(teamId);
        if (leagueIds == null) {
            throw new IllegalStateException("Current league information is missing. teamId=" + teamId);
        }
        boolean supported = leagueIds.stream().anyMatch(supportedLeagueRanks::containsKey);
        if (!supported) {
            log.info("Current club candidate excluded: no supported domestic league. teamId={}, leagueIds={}",
                    teamId, leagueIds);
        }
        return supported;
    }
}
