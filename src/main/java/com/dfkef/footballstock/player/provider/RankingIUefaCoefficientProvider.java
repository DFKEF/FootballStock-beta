package com.dfkef.footballstock.player.provider;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Map;
import java.util.List;

/**
 * rankingiuefa.pl 어댑터 (D41) — 인증 없는 읽기 전용 공개 JSON.
 * <pre>{@code
 * GET https://api.rankingiuefa.pl/countries/five-years/{baseYear}
 * }</pre>
 * 개인 운영 사이트라 언제든 사라질 수 있다는 전제로 검증 자료를 재현할 때만 사용한다.
 * 상장 런타임의 리그 강도 소스는 Opta 스냅샷이며 이 구현체를 자동 동기화하지 않는다.
 */
@Component
public class RankingIUefaCoefficientProvider implements AssociationCoefficientProvider {

    private static final String BASE_URL =
            "https://api.rankingiuefa.pl";

    private final RestClient restClient =
            RestClient.create(BASE_URL);

    @Override
    public String providerKey() {
        return "RANKINGIUEFA";
    }

    /**
     * TODO 3단계: {@code RestClient}로 호출 → 응답의 소수 계수를 × 1,000 정수로 환산.
     * <p>
     * 구현 날 셀프 체크 1회: England 응답값을 UEFA 공식 발표값과 수기 대조 —
     * 값이 다르면 {@code baseYear} 매핑이 한 칸 밀린 것이다.
     */
    @Override
    public List<AssociationCoefficient> fetchByBaseYear(int baseYear) {

        RankingIUefaApiResponse response = restClient.get()
                .uri("/countries/five-years/{baseYear}", baseYear)
                .retrieve()
                .body(RankingIUefaApiResponse.class);

        if (response == null) {
            throw new IllegalStateException("No response from RankingIUefa.");
        }
        if (response.baseYear() != baseYear) {
            throw new IllegalStateException("Request year and response year do not match.");
        }

        return response.rows().stream()
                .map(row -> new AssociationCoefficient(
                        row.country(),
                        row.rank(),
                        row.total().movePointRight(3).longValueExact()))
                .sorted(Comparator.comparingInt(AssociationCoefficient::rank))
                .distinct()
                .toList();
    }

    record RankingIUefaApiResponse(
            int baseYear,
            String seasonLabel,
            List<SeasonColumn> columns,
            List<CountryRow> rows
    ) {
    }

    record SeasonColumn(
            String key,
            String title
    ) {
    }

    record CountryRow(
            int rank,
            String country,
            BigDecimal total,
            Map<String, BigDecimal> years,
            Integer totalParticipants,
            Integer activeParticipants
    ) {
    }
}
