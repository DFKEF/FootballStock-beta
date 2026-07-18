package com.dfkef.footballstock.player.provider;

import org.springframework.stereotype.Component;

/**
 * rankingiuefa.pl 어댑터 (D41) — 인증 없는 읽기 전용 공개 JSON.
 * <pre>{@code
 * GET https://api.rankingiuefa.pl/countries/five-years/{baseYear}
 * }</pre>
 * 개인 운영 사이트라 언제든 사라질 수 있다는 전제로 설계한다: 이미 저장된
 * 스냅샷은 외부 장애와 무관하게 계속 쓰이고, 사이트가 죽으면 이 구현체만 교체한다.
 */
@Component
public class RankingIUefaCoefficientProvider implements AssociationCoefficientProvider {

    @Override
    public String providerKey() {
        return "RANKINGIUEFA";
    }

    /**
     * TODO Week 1: {@code RestClient}로 호출 → 응답의 소수 계수를 × 1,000 정수로 환산.
     * <p>
     * 구현 날 셀프 체크 1회: England 응답값을 UEFA 공식 발표값과 수기 대조 —
     * 값이 다르면 {@code baseYear} 매핑이 한 칸 밀린 것이다.
     */
    @Override
    public AssociationCoefficientResponse fetchByBaseYear(int baseYear) {
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
