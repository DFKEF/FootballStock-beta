package com.dfkef.footballstock.player.service;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import com.dfkef.footballstock.player.provider.AssociationCoefficientProvider;
import com.dfkef.footballstock.player.provider.AssociationCoefficientProvider.AssociationCoefficient;
import com.dfkef.footballstock.player.provider.AssociationCoefficientProvider.AssociationCoefficientResponse;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;

/**
 * {@link LeagueStrengthSyncService} 스펙 테스트 (TDD RED).
 * <p>
 * 검증 규칙 (D41, FORMULAS §2.2):
 * <ul>
 *   <li>같은 baseYear 스냅샷이 이미 있으면 provider를 부르지 않는다 — 저장 후 불변,
 *       재조회·덮어쓰기 금지 (같은 (baseYear, association) 중복은 이 선차단 +
 *       DB UNIQUE(base_year, association_name)로 막는다)</li>
 *   <li>응답 검증: 요청·응답 baseYear 일치, 50개국 이상, rank 1 협회가 유일하고 그
 *       계수가 최대값, 전 계수 양수, 협회 중복 없음 — 하나라도 어기면 저장 없이 실패</li>
 *   <li>multiplier = clamp(√(계수 ÷ 1위 계수) × 1000, 600, 1000) —
 *       {@link LeagueStrengthCalculator}(구현 완료)에 위임하므로 실물을 주입해
 *       손계산 값으로 결과를 단언한다</li>
 *   <li>스냅샷에 baseYear·rank·rawCoefficientMilli·source(providerKey)·응답 원문
 *       해시·fetchedAt(주입 Clock)을 보존한다</li>
 * </ul>
 * 예외의 구체 타입은 구현 시 확정 — 여기서는 RuntimeException 계열로만 단언한다.
 * 저장 방식은 "전 협회 스냅샷 INSERT"이므로 {@code saveAll} 일괄 저장을 스펙으로 삼았다.
 */
@Disabled("3단계: 리그 강도 스냅샷 동기화 구현 후 활성화")
class LeagueStrengthSyncServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-23T09:00:00Z");
    private static final int BASE_YEAR = 2022;

    private final AssociationCoefficientProvider provider = mock(AssociationCoefficientProvider.class);
    private final LeagueStrengthSnapshotRepository snapshotRepository =
            mock(LeagueStrengthSnapshotRepository.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    // 순수 계산기는 목이 아니라 실물 — 위임 결과를 손계산 오라클로 그대로 단언한다
    private final LeagueStrengthSyncService service = new LeagueStrengthSyncService(
            provider, snapshotRepository, new LeagueStrengthCalculator(), clock);

    private static AssociationCoefficient coeff(String name, int rank, long rawMilli) {
        return new AssociationCoefficient(name, rank, rawMilli);
    }

    /**
     * 검증을 통과하는 50개국 응답 — 1위 England 100.000, 2위 Spain 90.000,
     * 3위 Portugal 55.000, 4~50위는 양수 계수의 채움 협회.
     */
    private static List<AssociationCoefficient> validCoefficients() {
        List<AssociationCoefficient> list = new ArrayList<>();
        list.add(coeff("England", 1, 100_000L));
        list.add(coeff("Spain", 2, 90_000L));
        list.add(coeff("Portugal", 3, 55_000L));
        for (int rank = 4; rank <= 50; rank++) {
            // 48,000부터 25,000까지 단조 감소 — 전부 양수, 1위 계수 미만
            list.add(coeff("Country" + rank, rank, 50_000L - rank * 500L));
        }
        return list;
    }

    private void givenValidResponse() {
        when(snapshotRepository.existsByBaseYear(BASE_YEAR)).thenReturn(false);
        when(provider.providerKey()).thenReturn("TESTPROV");
        when(provider.fetchByBaseYear(BASE_YEAR)).thenReturn(
                new AssociationCoefficientResponse(BASE_YEAR, "HASH-2022", validCoefficients()));
    }

    @SuppressWarnings("unchecked")
    private List<LeagueStrengthSnapshot> capturedSnapshots() {
        ArgumentCaptor<List<LeagueStrengthSnapshot>> captor = ArgumentCaptor.forClass(List.class);
        verify(snapshotRepository).saveAll(captor.capture());
        return captor.getValue();
    }

    private static LeagueStrengthSnapshot findByName(List<LeagueStrengthSnapshot> saved, String name) {
        return saved.stream()
                .filter(s -> name.equals(s.getAssociationName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("snapshot not saved for " + name));
    }

    private static void assertRejectedWithoutTodoException(Executable action) {
        RuntimeException exception = assertThrows(RuntimeException.class, action);
        assertFalse(exception instanceof UnsupportedOperationException,
                "TODO 예외가 입력 검증 성공으로 처리되면 안 된다");
    }

    @Test
    @DisplayName("이미 있는 연도: provider를 부르지도, 다시 저장하지도 않는다 (불변 — D41)")
    void skipsWhenSnapshotAlreadyExists() {
        // given
        when(snapshotRepository.existsByBaseYear(BASE_YEAR)).thenReturn(true);

        // when
        service.syncIfMissing(BASE_YEAR);

        // then — 외부 장애와 무관하게 기존 동결값을 그대로 쓴다. 재조회 자체가 금지
        verify(provider, never()).fetchByBaseYear(anyInt());
        verify(snapshotRepository, never()).saveAll(any());
        verify(snapshotRepository, never()).save(any());
    }

    @Test
    @DisplayName("정상 동기화: 전 협회를 multiplier 환산해 저장한다 — √비율·[600,1000] clamp")
    void savesAllAssociationsWithMultiplier() {
        // given
        givenValidResponse();

        // when
        service.syncIfMissing(BASE_YEAR);

        // then
        List<LeagueStrengthSnapshot> saved = capturedSnapshots();
        assertEquals(50, saved.size());

        // England(1위): 100,000 ÷ 100,000 = 1.0 → √1.0 = 1.0 → 1000 (1위 리그가 기준)
        assertEquals(1_000L, findByName(saved, "England").getStrengthMultiplierMilli());
        // Spain: 90,000 ÷ 100,000 = 0.9 → √0.9 = 0.94868… → round 949
        assertEquals(949L, findByName(saved, "Spain").getStrengthMultiplierMilli());
        // Portugal: 55,000 ÷ 100,000 = 0.55 → √0.55 = 0.74162… → round 742
        assertEquals(742L, findByName(saved, "Portugal").getStrengthMultiplierMilli());
    }

    @Test
    @DisplayName("정상 동기화: 원본 계수·순위·출처·응답 해시·수집 시각을 그대로 보존한다 (감사용)")
    void preservesAuditFields() {
        // given
        givenValidResponse();

        // when
        service.syncIfMissing(BASE_YEAR);

        // then
        List<LeagueStrengthSnapshot> saved = capturedSnapshots();
        LeagueStrengthSnapshot portugal = findByName(saved, "Portugal");
        assertEquals(BASE_YEAR, portugal.getBaseYear());
        assertEquals(3, portugal.getRank());
        assertEquals(55_000L, portugal.getRawCoefficientMilli()); // 원본 계수는 환산 없이 그대로
        for (LeagueStrengthSnapshot snapshot : saved) {
            assertEquals("TESTPROV", snapshot.getSource());        // providerKey 기록
            assertEquals("HASH-2022", snapshot.getRawResponseHash()); // 응답 원문 해시 보존
            assertEquals(NOW, snapshot.getFetchedAt());            // 주입 Clock — Instant.now() 금지
            // clamp 불변식: 어떤 협회든 [600, 1000]을 벗어날 수 없다
            assertTrue(snapshot.getStrengthMultiplierMilli() >= 600L
                    && snapshot.getStrengthMultiplierMilli() <= 1_000L);
        }
    }

    @Test
    @DisplayName("검증 실패: 요청 연도와 응답 baseYear가 다르면 저장 없이 실패")
    void rejectsBaseYearMismatch() {
        // given — 2022를 요청했는데 응답 본문은 2023
        when(snapshotRepository.existsByBaseYear(BASE_YEAR)).thenReturn(false);
        when(provider.fetchByBaseYear(BASE_YEAR)).thenReturn(
                new AssociationCoefficientResponse(2023, "HASH-2023", validCoefficients()));

        // when · then — 엉뚱한 연도 계수로 상장 근거를 만들면 안 된다 (look-ahead 방지)
        assertRejectedWithoutTodoException(() -> service.syncIfMissing(BASE_YEAR));
        verify(snapshotRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("검증 실패: 50개국 미만이면 잘린 응답으로 보고 실패")
    void rejectsTruncatedResponse() {
        // given — 정상 목록에서 앞 10개만 남긴 잘린 응답
        when(snapshotRepository.existsByBaseYear(BASE_YEAR)).thenReturn(false);
        when(provider.fetchByBaseYear(BASE_YEAR)).thenReturn(new AssociationCoefficientResponse(
                BASE_YEAR, "HASH-2022", validCoefficients().subList(0, 10)));

        // when · then
        assertRejectedWithoutTodoException(() -> service.syncIfMissing(BASE_YEAR));
        verify(snapshotRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("검증 실패: rank 1의 계수가 응답 내 최대값이 아니면 실패")
    void rejectsWhenRankOneIsNotMax() {
        // given — 2위 Spain(110.000)이 1위 England(100.000)보다 큰 모순 응답
        List<AssociationCoefficient> coeffs = validCoefficients();
        coeffs.set(1, coeff("Spain", 2, 110_000L));
        when(snapshotRepository.existsByBaseYear(BASE_YEAR)).thenReturn(false);
        when(provider.fetchByBaseYear(BASE_YEAR)).thenReturn(
                new AssociationCoefficientResponse(BASE_YEAR, "HASH-2022", coeffs));

        // when · then — 1위 기준이 틀리면 모든 협회의 multiplier가 함께 틀어진다
        assertRejectedWithoutTodoException(() -> service.syncIfMissing(BASE_YEAR));
        verify(snapshotRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("검증 실패: rank 1 협회가 둘이면 실패 (유일성)")
    void rejectsDuplicateRankOne() {
        // given — England와 Spain이 둘 다 rank 1
        List<AssociationCoefficient> coeffs = validCoefficients();
        coeffs.set(1, coeff("Spain", 1, 90_000L));
        when(snapshotRepository.existsByBaseYear(BASE_YEAR)).thenReturn(false);
        when(provider.fetchByBaseYear(BASE_YEAR)).thenReturn(
                new AssociationCoefficientResponse(BASE_YEAR, "HASH-2022", coeffs));

        // when · then
        assertRejectedWithoutTodoException(() -> service.syncIfMissing(BASE_YEAR));
        verify(snapshotRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("검증 실패: 0 이하 계수가 섞이면 실패 (전 계수 양수)")
    void rejectsNonPositiveCoefficient() {
        // given — 마지막 협회의 계수를 0으로 오염
        List<AssociationCoefficient> coeffs = validCoefficients();
        coeffs.set(coeffs.size() - 1, coeff("Country50", 50, 0L));
        when(snapshotRepository.existsByBaseYear(BASE_YEAR)).thenReturn(false);
        when(provider.fetchByBaseYear(BASE_YEAR)).thenReturn(
                new AssociationCoefficientResponse(BASE_YEAR, "HASH-2022", coeffs));

        // when · then
        assertRejectedWithoutTodoException(() -> service.syncIfMissing(BASE_YEAR));
        verify(snapshotRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("검증 실패: 같은 협회가 두 번 나오면 실패 (중복 없음)")
    void rejectsDuplicateAssociation() {
        // given — Portugal이 두 항목으로 중복된 응답 (개수는 50을 유지해 중복만 깨뜨린다)
        List<AssociationCoefficient> coeffs = validCoefficients();
        coeffs.set(3, coeff("Portugal", 4, 48_000L));
        when(snapshotRepository.existsByBaseYear(BASE_YEAR)).thenReturn(false);
        when(provider.fetchByBaseYear(BASE_YEAR)).thenReturn(
                new AssociationCoefficientResponse(BASE_YEAR, "HASH-2022", coeffs));

        // when · then — DB UNIQUE에 닿기 전에 응답 검증 단계에서 걸러야 부분 저장이 없다
        assertRejectedWithoutTodoException(() -> service.syncIfMissing(BASE_YEAR));
        verify(snapshotRepository, never()).saveAll(any());
    }
}
