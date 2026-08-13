package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.OrderSide;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link OrderValidator} — 주문 접수 검증 (§4.1 접수 검증, D16 가격 밴드).
 * <p>
 * 밴드 규칙: 지정가는 기준가(직전 체결가, 없으면 상장가)의 ±30% 이내만 접수.
 * 기준가를 정하는 일(직전 체결가 조회·상장가 폴백)은 호출부(OrderService)의 몫이고,
 * 이 클래스는 (지정가, 기준가) 두 값의 비교만 책임진다.
 * <p>
 * <b>오라클 주의:</b> ±30% 경계가 소수로 떨어질 때(예: 기준가 101pt → 하한 70.7pt)의
 * 내림/올림 규칙이 문서에 없다. 그래서 여기서는 30%가 pt 정수로 정확히 떨어지는
 * 기준가(1,000 / 5,030)만 사용했다. 소수 경계 규칙이 확정되면 케이스를 추가할 것.
 *
 * 자기 교차 메서드는 호출부가 같은 회원·같은 종목의 활성 반대 주문 최우선가만
 * 넘긴다는 계약을 전제로, 접수 가격이 그 가격에 닿거나 넘어서는 경계를 판정한다.
 *
 * <h2>이 클래스에 없는 검증 (다른 곳 담당)</h2>
 * <ul>
 *   <li>수량 최소 1주·정수: {@code OrderRequest}의 Bean Validation(@Min(1)) 담당</li>
 *   <li>틱 1pt 정수: price 타입이 long이라 구조적으로 보장</li>
 *   <li>SUSPENDED 종목 신규 주문 거절: OrderValidator에 해당 메서드가 없고
 *       전용 ErrorCode도 아직 없다. Player.status 검증(§4 종주 2단계 "status==LISTED")
 *       메서드·에러 코드가 생기면 테스트 추가할 것 (취소는 SUSPENDED여도 허용)</li>
 * </ul>
 */
class OrderValidatorTest {

    private final OrderValidator validator = new OrderValidator();

    @Nested
    @DisplayName("가격 밴드 ±30% — validatePriceBand (D16)")
    class PriceBand {

        @ParameterizedTest(name = "기준가 {1}pt일 때 지정가 {0}pt → 접수 ({2})")
        @CsvSource({
                // 기준가 1,000pt: 하한 1000×0.7 = 700, 상한 1000×1.3 = 1,300
                "1000, 1000, 기준가 그대로",
                " 700, 1000, 하한 경계 — 정확히 −30%",
                "1300, 1000, 상한 경계 — 정확히 +30%",
                // 기준가 5,030pt (SCENARIOS S3의 체결가): 5030×0.7 = 3,521 / 5030×1.3 = 6,539
                "3521, 5030, 직전 체결가 기준 하한 경계",
                "6539, 5030, 직전 체결가 기준 상한 경계",
        })
        @DisplayName("밴드 안이면 예외 없이 통과")
        void insideBandIsAccepted(long price, long referencePrice, String label) {
            assertDoesNotThrow(() -> validator.validatePriceBand(price, referencePrice));
        }

        @ParameterizedTest(name = "기준가 {1}pt일 때 지정가 {0}pt → 거절 ({2})")
        @CsvSource({
                // 경계값 분석: 경계 바로 바깥 1pt에서 갈려야 한다 (>= 를 > 로 잘못 쓰는 실수는 여기서만 드러남)
                " 699, 1000, 하한 바로 아래 (700−1)",
                "1301, 1000, 상한 바로 위 (1300+1)",
                "3520, 5030, 직전 체결가 기준 하한 바로 아래",
                "6540, 5030, 직전 체결가 기준 상한 바로 위",
        })
        @DisplayName("밴드 밖이면 PRICE_OUT_OF_BAND로 거절")
        void outsideBandIsRejected(long price, long referencePrice, String label) {
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> validator.validatePriceBand(price, referencePrice));

            assertEquals(ErrorCode.PRICE_OUT_OF_BAND, ex.getErrorCode());
        }
    }

    @Nested
    @DisplayName("자기 교차 — validateSelfCross")
    class SelfCross {

        @Test
        @DisplayName("활성 반대 주문이 없으면 매수·매도 모두 통과한다")
        void noOwnOppositeOrderIsAccepted() {
            assertDoesNotThrow(() -> validator.validateSelfCross(OrderSide.BUY, 900L, null));
            assertDoesNotThrow(() -> validator.validateSelfCross(OrderSide.SELL, 900L, null));
        }

        @ParameterizedTest(name = "{0} {1}pt / 내 반대 최우선 {2}pt → 통과")
        @CsvSource({
                "BUY,  899, 900",
                "SELL, 901, 900",
        })
        @DisplayName("반대 주문 가격에 닿지 않으면 통과한다")
        void nonCrossingPriceIsAccepted(
                OrderSide side, long price, long bestOwnOppositePrice) {
            assertDoesNotThrow(
                    () -> validator.validateSelfCross(side, price, bestOwnOppositePrice));
        }

        @ParameterizedTest(name = "{0} {1}pt / 내 반대 최우선 {2}pt → 거절")
        @CsvSource({
                "BUY,  900, 900",
                "BUY,  901, 900",
                "SELL, 900, 900",
                "SELL, 899, 900",
        })
        @DisplayName("반대 주문 가격에 닿거나 넘으면 SELF_CROSS_ORDER로 거절한다")
        void crossingOrTouchingPriceIsRejected(
                OrderSide side, long price, long bestOwnOppositePrice) {
            BusinessException exception = assertThrows(
                    BusinessException.class,
                    () -> validator.validateSelfCross(side, price, bestOwnOppositePrice)
            );

            assertEquals(ErrorCode.SELF_CROSS_ORDER, exception.getErrorCode());
        }
    }
}
