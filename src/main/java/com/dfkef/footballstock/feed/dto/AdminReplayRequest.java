package com.dfkef.footballstock.feed.dto;

import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * 관리자 리플레이 API 요청 형식.
 * <p>
 * 요청 record만 묶어 두는 이름표 클래스라 인스턴스를 만들지 않는다.
 * <b>쓰는 곳</b> — {@code AdminReplayController.uploadFixtureFile}({@code odds} 파트).
 */
public final class AdminReplayRequest {

    private AdminReplayRequest() {
    }

    /**
     * 관리자가 한 북메이커의 Match Winner에서 옮겨 적는 1X2 decimal odds.
     * <p>
     * 업로드한 리플레이 파일에 odds가 없을 때만 쓰인다. 경기별 난이도 w가 킥오프 전 odds로 계산되기 때문이다(FORMULAS §4).
     * 세 값 모두 1보다 커야 하고 소수 셋째 자리까지만 받는다.
     *
     * @param homeWinOdds 홈 승 배당률
     * @param drawOdds 무승부 배당률
     * @param awayWinOdds 원정 승 배당률
     */
    public record Odds(
            @NotNull @DecimalMin(value = "1.000", inclusive = false) @Digits(integer = 12, fraction = 3)
            BigDecimal homeWinOdds,
            @NotNull @DecimalMin(value = "1.000", inclusive = false) @Digits(integer = 12, fraction = 3)
            BigDecimal drawOdds,
            @NotNull @DecimalMin(value = "1.000", inclusive = false) @Digits(integer = 12, fraction = 3)
            BigDecimal awayWinOdds
    ) {

        /** 외부 decimal odds를 프로젝트 표준인 ×1,000 정수로 바꾼다. 호출: {@code AdminReplayController.uploadFixtureFile}. */
        public OddsQuote toOddsQuote() {
            return new OddsQuote(
                    toMilli(homeWinOdds),
                    toMilli(drawOdds),
                    toMilli(awayWinOdds)
            );
        }

        /** 소수점을 오른쪽으로 세 칸 옮겨 정수로 만든다. 검증에서 셋째 자리까지만 받았으므로 버려지는 자리가 없다. */
        private long toMilli(BigDecimal odds) {
            return odds.movePointRight(3).longValueExact();
        }
    }
}
