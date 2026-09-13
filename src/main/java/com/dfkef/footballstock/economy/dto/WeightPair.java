package com.dfkef.footballstock.economy.dto;

/**
 * 홈·원정 팀별 가중치 쌍. 전부 {@code × 1,000} 고정 스케일 (부동소수점 금지, D22).
 *
 * @param homeWeightMilli 홈팀 {@code w × 1,000} — 범위 [500, 2000]
 * @param awayWeightMilli 원정팀 {@code w × 1,000}
 */
public record WeightPair(long homeWeightMilli, long awayWeightMilli) {
}
