package com.dfkef.footballstock.player.provider;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RankingIUefaCoefficientProviderTest {

    private final RankingIUefaCoefficientProvider provider = new RankingIUefaCoefficientProvider();

    @Test
    @DisplayName("재현용 UEFA 계수 provider 식별자를 반환한다")
    void returnsProviderKey() {
        assertEquals("RANKINGIUEFA", provider.providerKey());
    }

    @Test
    @Disabled("외부 개인 운영 사이트를 직접 호출하는 수동 재현 테스트")
    @DisplayName("수동 재현: 2024년 여름 계수는 순위 오름차순의 양수 값이다")
    void fetchByBaseYear() {
        List<AssociationCoefficientProvider.AssociationCoefficient> associationCoefficients = provider.fetchByBaseYear(2024);

        assertFalse(associationCoefficients.isEmpty());
        assertTrue(associationCoefficients.stream().allMatch(row -> row.rawCoefficientMilli() > 0));
        assertEquals(
                associationCoefficients.stream().map(AssociationCoefficientProvider.AssociationCoefficient::rank).sorted().toList(),
                associationCoefficients.stream().map(AssociationCoefficientProvider.AssociationCoefficient::rank).toList()
        );
    }
}
