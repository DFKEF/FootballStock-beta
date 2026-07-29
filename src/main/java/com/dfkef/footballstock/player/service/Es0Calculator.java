package com.dfkef.footballstock.player.service;

import org.springframework.stereotype.Component;

/**
 * 기대 기준선 E[S]₀ 산정기 — 순수 함수, DB 없이 단위 테스트 가능 (§6.4 피라미드 ①).
 * <p>
 * 규칙 (§3.3): 최근 2시즌 70:30 가중평균, 분모는 팀 전체 경기(결장은 0점으로 포함, D26),
 * 하한 {@code 0.5}(=500milli)만 있고 상한은 없다 (D26).
 * 부분 데이터 혼합 공식({@code n₀ = 5}, D35②)은 v1.1 범위다.
 */
@Component
public class Es0Calculator {

    private static final long MIN_ES0_MILLI = 500L;

    /**
     * E[S]₀를 계산한다.
     * 환산을 마친 두 시즌의 {@code ΣS*}와 각 시즌 소속팀의 전체 공식 경기 수를 받는다.
     *
     * @param prevSeasonAdjustedSumSMilli 직전 시즌 {@code ΣS* × 1,000}
     * @param prevSeasonTeamGames 직전 시즌 소속팀 전체 공식 경기 수
     * @param prevPrevSeasonAdjustedSumSMilli 지지난 시즌 {@code ΣS* × 1,000}
     * @param prevPrevSeasonTeamGames 지지난 시즌 소속팀 전체 공식 경기 수
     * @return {@code E[S]₀ × 1,000} 고정 스케일 값
     * @throws IllegalArgumentException 경기 수가 양수가 아니거나 {@code ΣS*}가 음수인 경우
     */
    public long calculateMilli(long prevSeasonAdjustedSumSMilli, int prevSeasonTeamGames,
                               long prevPrevSeasonAdjustedSumSMilli, int prevPrevSeasonTeamGames) {

        if (prevSeasonTeamGames <= 0 || prevPrevSeasonTeamGames <= 0) {
            throw new IllegalArgumentException("Team games must be positive");
        }

        if (prevSeasonAdjustedSumSMilli < 0 || prevPrevSeasonAdjustedSumSMilli < 0) {
            throw new IllegalArgumentException("Adjusted score sums must not be negative");
        }

        long numerator =
                70L * prevSeasonAdjustedSumSMilli * prevPrevSeasonTeamGames
                        + 30L * prevPrevSeasonAdjustedSumSMilli * prevSeasonTeamGames;
        long denominator = 100L * prevSeasonTeamGames * prevPrevSeasonTeamGames;

        return Math.max(Math.floorDiv(numerator, denominator), MIN_ES0_MILLI);
    }
}
