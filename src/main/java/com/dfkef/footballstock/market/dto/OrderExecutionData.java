package com.dfkef.footballstock.market.dto;

import com.dfkef.footballstock.market.domain.OrderRejectionReason;

/**
 * 주문 접수 검증 결과와 명령 경계의 동기 이벤트를 담는 record 묶음.
 * <p>
 * record만 묶어 두는 이름표 클래스라 인스턴스를 만들지 않는다.
 */
public final class OrderExecutionData {
    private OrderExecutionData() {
    }

    /**
     * 고정 의도를 접수해도 되는지 미리 본 결과.
     * <p>
     * 예외를 던지지 않고 거절 사유를 값으로 돌려준다. 그래야 호출부가 "정상 거절(패닉은 REJECTED로 종료)"과
     * "기술 실패(롤백 후 재시도)"를 구분할 수 있다.
     * <b>만드는 곳</b> — {@code OrderExecutor.checkOrderSubmission}. <b>쓰는 곳</b> — {@code BotOrderService.submitBotSignal}.
     *
     * @param feeRateBp 이번 접수에 고정할 수수료율(BP)
     * @param rejectionReason 정상 거절 사유. 접수 가능하면 null
     */
    public record OrderValidationResult(int feeRateBp, OrderRejectionReason rejectionReason) {
    }

    /**
     * 선수 락·거래 상태 확인 뒤, 신규 주문의 검증·예약 전에 발행하는 동기 이벤트.
     * OrderService가 만들고 BotOrderService가 같은 트랜잭션에서 받는다.
     * <p>
     * <b>받는 쪽</b>: {@code BotOrderService.onOrderSubmissionStarted}
     * <ul>
     *   <li>새 주문이 들어오기 전에 MM 호가를 최신 자산·N으로 맞춘다.</li>
     *   <li>상장 직후나 재시작 뒤처럼 MM 호가가 비어 있어도 사용자 주문이 빈 호가창을 보지 않게 하려는 것이다.</li>
     * </ul>
     *
     * @param playerId 주문 대상 선수 ID
     * @param memberId 주문자 회원 ID
     */
    public record OrderSubmissionStarted(long playerId, long memberId) {
    }

    /**
     * 주문 접수·매칭 또는 취소·예약 해제 완료 후 발행하는 동기 이벤트.
     * OrderService가 만들고 BotOrderService가 같은 트랜잭션에서 받는다.
     * <p>
     * <b>받는 쪽</b>: {@code BotOrderService.onOrderBookChanged}. 체결로 바뀐 N·자산이나 취소로 바뀐 호가창을 MM 호가에 반영한다.
     *
     * @param playerId 변경된 호가창의 선수 ID
     */
    public record OrderBookChanged(long playerId) {
    }
}
