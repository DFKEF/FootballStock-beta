package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import com.dfkef.footballstock.player.provider.AssociationCoefficientProvider;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import java.time.Clock;
import java.util.List;
import java.util.stream.Stream;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * UEFA 국가계수 자동 동기화 (D41) — 외부 I/O는 전부 여기서 끝낸다.
 * <p>
 * 앱 시작/백필 시 필요한 {@code baseYear} 스냅샷이 없을 때만 조회 → 검증 →
 * multiplier 환산 → 불변 저장한다. 기존 스냅샷은 절대 덮어쓰지 않으며(외부 장애
 * 시 그대로 사용), 필요한 스냅샷이 전혀 없으면 상장을 명시적으로 실패시킨다 —
 * <b>1.0 자동 폴백 금지</b> (D41). 상장 요청 처리 중에는 외부 API를 호출하지 않는다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class LeagueStrengthSyncService {

    private final Logger logger = LoggerFactory.getLogger(LeagueStrengthSyncService.class);
    private final AssociationCoefficientProvider provider;
    private final LeagueStrengthSnapshotRepository snapshotRepository;
    private final LeagueStrengthCalculator leagueStrengthCalculator;
    private final Clock clock;


    /**
     * 해당 연도 스냅샷이 없으면 동기화한다.
     * <p>
     * TODO 3단계 ({@code @Transactional}):
     * <ol>
     *   <li>{@code existsByBaseYear}로 이미 있으면 즉시 반환 (불변 — 재조회 금지)
     *   <li>provider 호출 → 검증: rank 1 협회가 정확히 하나이고 그 계수가 응답 내 최대값과 일치,
     *       전 계수 양수, 협회 중복 없음 (D41)
     *   <li>해당 시즌 UEFA 계수 1위 리그 대비 multiplier 환산
     *       ({@code LeagueStrengthCalculator}) 후
     *       전 협회 스냅샷 INSERT
     * </ol>
     *
     * @param baseYear 동기화할 기준 연도 (예: 2022, 2023)
     */
    @Transactional
    public void syncIfMissing(int baseYear) {

        if(snapshotRepository.existsByBaseYear(baseYear)) return;

        List<AssociationCoefficientProvider.AssociationCoefficient> list =
                provider.fetchByBaseYear(baseYear);

        long rankOneCount = list.stream()
                .filter(coefficient -> coefficient.rank() == 1)
                .count();

        long associationCount = list.stream()
                .map(AssociationCoefficientProvider.AssociationCoefficient::associationName)
                .distinct()
                .count();

        if (associationCount != list.size()) {
            throw new IllegalStateException("Duplicate associations found.");
        }

        if (rankOneCount != 1) {
            throw new IllegalStateException("Exactly one rank-1 association is required.");
        }

        AssociationCoefficientProvider.AssociationCoefficient TopLeague =
                list.getFirst();

        List<LeagueStrengthSnapshot> snapshots = list.parallelStream()
                .map(league -> {
                    long c = leagueStrengthCalculator.domesticLeagueMultiplierMilli(
                            league.rawCoefficientMilli(), TopLeague.rawCoefficientMilli());
                    return LeagueStrengthSnapshot.builder()
                            .baseYear(baseYear)
                            .associationName(league.associationName())
                            .rank(league.rank())
                            .rawCoefficientMilli(league.rawCoefficientMilli())
                            .strengthMultiplierMilli(c)
                            .source(provider.providerKey())
                            .fetchedAt(clock.instant())
                            .build();
                }).toList();


        snapshotRepository.saveAll(snapshots);
    }
}
