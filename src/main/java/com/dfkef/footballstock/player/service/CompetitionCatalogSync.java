package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.player.domain.Competition;
import com.dfkef.footballstock.player.domain.CompetitionClassification;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * CSV 한 장이 소유하는 대회 카탈로그와 분류를 현재 내용에 맞춘다.
 * <p>
 * <b>왜 있나</b> — 리그 CSV와 컵 CSV가 같은 {@code competition}·{@code competition_classification} 표를 나눠 소유한다.
 * 각 업로드는 자기가 소유한 분류({@code ownedTypes})의 행만 지우고 다른 CSV의 행은 건드리지 않는다.
 * <p>
 * <b>호출하는 곳</b> — {@code LeagueCatalogImporter}({@code DOMESTIC_LEAGUE}), {@code CupCatalogImporter}(그 밖의 분류 전부).
 */
@Component
@RequiredArgsConstructor
public class CompetitionCatalogSync {

    private final CompetitionRepository competitionRepository;
    private final CompetitionClassificationRepository classificationRepository;
    private final LeagueStrengthSnapshotRepository strengthSnapshotRepository;

    /**
     * CSV 내용대로 대회와 분류를 추가·갱신하고, 이번 파일에서 빠진 소유 대회를 지운다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>{@code ownedTypes}에 속하면서 이번 CSV에 없는 분류를 삭제 후보로 모은다.</li>
     *   <li>후보 중 리그 강도 스냅샷이 남아 있는 대회는 지우지 않고 {@code keptLeagueIds}로 돌려준다.</li>
     *   <li>나머지 후보는 분류와 대회 행을 함께 지운다.</li>
     *   <li>CSV의 대회는 없으면 새로 만들고, 값이 다르면 {@code Competition.update}·{@code CompetitionClassification.changeType}으로 고친다.</li>
     * </ol>
     * 값이 같은 행은 저장 목록에 넣지 않아 갱신 수({@code updated})에도 잡히지 않는다. 삭제와 저장은 한 트랜잭션이다.
     *
     * @param ownedTypes 이 CSV가 소유하는 대회 분류
     * @param entries CSV에서 읽은 대회 목록
     * @return 추가·갱신·삭제 건수와, 강도 스냅샷 때문에 남겨 둔 대회 번호
     */
    @Transactional
    public CatalogSyncResult sync(Set<CompetitionType> ownedTypes, List<CatalogEntry> entries) {
        Map<Long, CatalogEntry> entryByLeagueId = entries.stream()
                .collect(Collectors.toMap(CatalogEntry::leagueId, Function.identity()));

        // 이 CSV가 소유하지만 이번 파일에서 빠진 대회를 찾는다.
        List<CompetitionClassification> allClassifications = classificationRepository.findAll();
        Map<Long, CompetitionClassification> classificationByLeagueId = allClassifications.stream()
                .collect(Collectors.toMap(
                        CompetitionClassification::getApiFootballLeagueId,
                        Function.identity()));
        List<CompetitionClassification> deletionCandidates = allClassifications.stream()
                .filter(classification -> ownedTypes.contains(classification.getCompetitionType()))
                .filter(classification -> !entryByLeagueId.containsKey(
                        classification.getApiFootballLeagueId()))
                .toList();

        List<Long> keptLeagueIds = new ArrayList<>();
        List<CompetitionClassification> classificationsToDelete = new ArrayList<>();
        for (CompetitionClassification candidate : deletionCandidates) {
            long leagueId = candidate.getApiFootballLeagueId();
            // 이미 강도 스냅샷을 만든 리그는 상장 계산이 참조할 수 있으므로 지우지 않고 목록으로만 알린다.
            if (strengthSnapshotRepository.existsByLeagueId(leagueId)) {
                keptLeagueIds.add(leagueId);
            } else {
                classificationsToDelete.add(candidate);
            }
        }

        List<Long> leagueIdsToDelete = classificationsToDelete.stream()
                .map(CompetitionClassification::getApiFootballLeagueId)
                .toList();
        List<Competition> competitionsToDelete = competitionRepository.findAllById(leagueIdsToDelete);
        classificationRepository.deleteAll(classificationsToDelete);
        competitionRepository.deleteAll(competitionsToDelete);

        // CSV에 있는 대회와 분류 중 새 값만 저장한다.
        Set<Long> entryLeagueIds = new HashSet<>(entryByLeagueId.keySet());
        Map<Long, Competition> competitionByLeagueId = competitionRepository
                .findAllById(entryLeagueIds).stream()
                .collect(Collectors.toMap(Competition::getApiFootballLeagueId, Function.identity()));
        List<Competition> competitionsToSave = new ArrayList<>();
        List<CompetitionClassification> classificationsToSave = new ArrayList<>();
        int added = 0;
        int updated = 0;

        for (CatalogEntry entry : entries) {
            Competition competition = competitionByLeagueId.get(entry.leagueId());
            CompetitionClassification classification = classificationByLeagueId.get(entry.leagueId());
            boolean changed = false;

            if (competition == null) {
                competition = Competition.builder()
                        .apiFootballLeagueId(entry.leagueId())
                        .countryName(entry.countryName())
                        .name(entry.name())
                        .listingSupported(entry.listingSupported())
                        .fixtureSupported(entry.fixtureSupported())
                        .build();
                competitionsToSave.add(competition);
                added++;
            } else if (!competition.sameAs(
                    entry.countryName(),
                    entry.name(),
                    entry.listingSupported(),
                    entry.fixtureSupported())) {
                competition.update(
                        entry.countryName(),
                        entry.name(),
                        entry.listingSupported(),
                        entry.fixtureSupported());
                competitionsToSave.add(competition);
                changed = true;
            }

            if (classification == null) {
                classificationsToSave.add(CompetitionClassification.builder()
                        .apiFootballLeagueId(entry.leagueId())
                        .competitionType(entry.competitionType())
                        .build());
                // 분류만 새로 생긴 경우다. 대회가 원래 있던 행이면 갱신으로 세고, 방금 추가한 대회면 added로 이미 셌다.
                changed = competitionByLeagueId.containsKey(entry.leagueId());
            } else if (classification.getCompetitionType() != entry.competitionType()) {
                classification.changeType(entry.competitionType());
                classificationsToSave.add(classification);
                changed = true;
            }

            if (changed) {
                updated++;
            }
        }

        competitionRepository.saveAll(competitionsToSave);
        classificationRepository.saveAll(classificationsToSave);
        keptLeagueIds.sort(Long::compareTo);
        return new CatalogSyncResult(
                added,
                updated,
                competitionsToDelete.size(),
                List.copyOf(keptLeagueIds));
    }

    /**
     * CSV 한 줄에서 읽은 대회 하나.
     *
     * @param leagueId API-Football {@code league.id}
     * @param countryName 국가 이름
     * @param name 대회 이름
     * @param listingSupported 선수 통계를 제공하는 대회인지 (CSV {@code players_statistics})
     * @param fixtureSupported 경기별 선수 통계를 제공하는 대회인지 (CSV {@code fixtures_players_statistics}·{@code fixtures_players})
     * @param competitionType 내부 대회 분류
     */
    public record CatalogEntry(
            long leagueId,
            String countryName,
            String name,
            boolean listingSupported,
            boolean fixtureSupported,
            CompetitionType competitionType
    ) {
    }

    /**
     * 동기화 결과 요약 — 관리자 업로드 응답으로 그대로 나간다.
     *
     * @param added 새로 저장한 대회 수
     * @param updated 이름·지원 여부·분류가 바뀐 대회 수
     * @param deleted 이번 CSV에서 빠져 지운 대회 수
     * @param keptLeagueIds 이번 CSV에서 빠졌지만 강도 스냅샷이 있어 남겨 둔 대회 번호(오름차순)
     */
    public record CatalogSyncResult(
            int added,
            int updated,
            int deleted,
            List<Long> keptLeagueIds
    ) {
    }
}
