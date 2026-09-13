package com.dfkef.footballstock.player.provider.dto;

import com.dfkef.footballstock.player.provider.RankingIUefaCoefficientProvider;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** RankingIUefaCoefficientProvider에서 사용하는 관련 데이터 묶음. */
public final class RankingIUefaData {
    private RankingIUefaData() {
    }

    public record RankingIUefaApiResponse(
            int baseYear,
            String seasonLabel,
            List<SeasonColumn> columns,
            List<CountryRow> rows
    ) {
    }

    public record SeasonColumn(
            String key,
            String title
    ) {
    }

    public record CountryRow(
            int rank,
            String country,
            BigDecimal total,
            Map<String, BigDecimal> years,
            Integer totalParticipants,
            Integer activeParticipants
    ) {
    }
}
