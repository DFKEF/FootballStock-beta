package com.dfkef.footballstock.player.provider;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RankingIUefaCoefficientProviderTest {

    RankingIUefaCoefficientProvider provider = new RankingIUefaCoefficientProvider();

    @Test
    @DisplayName("작동 테스트: 2024년 여름 기준")
    void fetchByBaseYear() {
        List<AssociationCoefficientProvider.AssociationCoefficient> associationCoefficients = provider.fetchByBaseYear(2024);
        associationCoefficients.forEach(System.out::println);
    }
}