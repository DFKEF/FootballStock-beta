package com.dfkef.footballstock.player.provider;

import com.dfkef.footballstock.player.provider.dto.AssociationCoefficient;
import com.dfkef.footballstock.player.provider.dto.RankingIUefaData.RankingIUefaApiResponse;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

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
     * 기준 연도의 협회별 UEFA 5년 계수를 받아 × 1,000 정수로 바꿔 순위순으로 돌려준다.
     * <p>
     * 응답 연도가 요청 연도와 다르면 실패시킨다. 소수 계수는 {@code movePointRight(3)} 뒤 정확히 정수여야 한다
     * (소수 넷째 자리 이하가 있으면 예외). 같은 값의 중복 행은 {@code distinct}로 없앤다.
     * <p>
     * 셀프 체크: England 응답값을 UEFA 공식 발표값과 수기 대조 — 값이 다르면 {@code baseYear} 매핑이 한 칸 밀린 것이다.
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



}
