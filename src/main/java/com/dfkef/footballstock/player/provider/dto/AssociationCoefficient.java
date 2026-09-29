package com.dfkef.footballstock.player.provider.dto;



/**
 * provider가 반환하는 협회 1건 — 계수는 × 1,000 정수 (D22 부동소수점 금지).
 * <p>
 * <b>만드는 곳</b> — {@code RankingIUefaCoefficientProvider.fetchByBaseYear}. UEFA 계수 비교 자료 재현용이며 운영 상장 계산에는 쓰지 않는다.
 *
 * @param associationName 협회 이름
 * @param rank 해당 기준 연도의 협회 순위
 * @param rawCoefficientMilli 원본 UEFA 5년 계수 × 1,000
 */
public record AssociationCoefficient(String associationName, int rank, long rawCoefficientMilli) {
}
