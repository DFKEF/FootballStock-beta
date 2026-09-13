package com.dfkef.footballstock.feed.provider.dto;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;

/**
 * 킥오프 전 1X2 decimal odds 한 벌 — 모든 소스가 이 모양으로 정규화된다.
 * <p>
 * 셋 다 × 1,000 고정 스케일 (D22 부동소수점 금지). 예: 배당률 1.57 → {@code 1570}.
 *
 * @param homeWinOddsMilli 홈 승 odds × 1,000
 * @param drawOddsMilli    무승부 odds × 1,000
 * @param awayWinOddsMilli 원정 승 odds × 1,000
 */
public record OddsQuote(long homeWinOddsMilli, long drawOddsMilli, long awayWinOddsMilli) {

    public OddsQuote {
        if (homeWinOddsMilli <= 1_000 || drawOddsMilli <= 1_000 || awayWinOddsMilli <= 1_000) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }
    }
}
