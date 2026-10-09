package com.dfkef.footballstock.economy.dto;

/**
 * 홈·원정 팀별 가중치 쌍. 전부 {@code × 1,000} 고정 스케일 (부동소수점 금지, D22).
 * <p>
 * <b>만드는 곳</b> — {@code FixtureWeightCalculator.calculate}. <b>쓰는 곳</b> — {@code FixtureSaveService}가 odds와 함께
 * {@code Fixture}의 홈·원정 난이도 필드에 동결한다. 배당 정산은 선수의 {@code teamSide}로 둘 중 하나를 고른다.
 *
 * @param homeWeightMilli 홈팀 {@code w × 1,000} — 범위 [500, 2000]
 * @param awayWeightMilli 원정팀 {@code w × 1,000}
 */
public record WeightPair(long homeWeightMilli, long awayWeightMilli) {
}
