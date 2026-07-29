package com.dfkef.footballstock.player.provider;

import java.util.List;

/**
 * UEFA 국가계수 검증·캘리브레이션용 소스 추상화(D41).
 * <p>
 * Opta를 런타임 리그 강도 소스로 채택한 뒤에도 비교 harness를 재현할 수 있도록
 * 유지한다. 이 provider의 응답은 {@code league_strength_snapshot} 런타임 임포트
 * 경로에 직접 저장하지 않는다.
 */
public interface AssociationCoefficientProvider {

    /**
     * provider를 식별하는 안정적인 키를 반환한다.
     *
     * @return provider 식별 키 (예: {@code "RANKINGIUEFA"})
     */
    String providerKey();

    /**
     * 해당 연도의 국가별 5년 계수 응답을 가져온다.
     *
     * @param baseYear 계수 확정 기준 연도 (예: 2022 = 2021/22 시즌 종료 시점)
     * @return 협회별 원본 계수 목록
     */
    List<AssociationCoefficient> fetchByBaseYear(int baseYear);

    /**
     * provider가 반환하는 협회 1건 — 계수는 × 1,000 정수 (D22 부동소수점 금지).
     *
     * @param associationName 협회 이름
     * @param rank 해당 기준 연도의 협회 순위
     * @param rawCoefficientMilli 원본 UEFA 5년 계수 × 1,000
     */
    record AssociationCoefficient(String associationName, int rank, long rawCoefficientMilli) {
    }
}
