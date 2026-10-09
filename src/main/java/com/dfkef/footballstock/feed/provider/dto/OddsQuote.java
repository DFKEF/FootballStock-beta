package com.dfkef.footballstock.feed.provider.dto;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;

/**
 * 킥오프 전 1X2 decimal odds 한 벌 — 모든 소스가 이 모양으로 정규화된다.
 * <p>
 * 셋 다 × 1,000 고정 스케일 (D22 부동소수점 금지). 예: 배당률 1.57 → {@code 1570}.
 * <p>
 * <b>만드는 곳</b> — {@code ApiFootballFixtureOddsProvider}, {@code ReplayFixtureOddsProvider}, 관리자 요청 본문(수기 경기 등록·odds 입력).
 * <b>쓰는 곳</b> — {@code FixtureSaveService}가 {@code FixtureWeightCalculator}로 홈·원정 {@code w}를 계산해 경기 행에 odds와 함께 동결한다.
 *
 * @param homeWinOddsMilli 홈 승 odds × 1,000
 * @param drawOddsMilli    무승부 odds × 1,000
 * @param awayWinOddsMilli 원정 승 odds × 1,000
 */
public record OddsQuote(long homeWinOddsMilli, long drawOddsMilli, long awayWinOddsMilli) {

    /** decimal odds는 1보다 커야 하므로 세 값 중 하나라도 1,000(= 1.0) 이하이면 {@code INVALID_FIXTURE}로 거절한다. */
    public OddsQuote {
        if (homeWinOddsMilli <= 1_000 || drawOddsMilli <= 1_000 || awayWinOddsMilli <= 1_000) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }
    }
}
