package com.dfkef.footballstock.bot.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Value 매매 회차에 속한 주문 한 건 (테이블 {@code value_trading_cycle_order}).
 * <p>
 * <b>왜 있나</b> — {@code orders} 테이블에는 회차 칸이 없다. 이 연결 행으로 체결 정산이 "이 체결이 어느 회차의 사용량인지"를
 * 찾고, 회차 판단이 "이 회차의 활성 주문이 남았는지"를 가린다.
 * <p>
 * <b>만드는 곳</b> — {@code ValueTradingCycleService.submit의 beforeMatch}(주문 저장 직후, 매칭 전. 즉시 체결도 같은 회차에 누적되게).
 * <b>읽는 곳</b> — {@code TradeSettler.settle}(회차 사용량), {@code ValueTradingCycleService}(회차별 주문 구분),
 * {@code OrderRepository.findExpiredBotOrderOwners}(회차 주문은 TTL 청소 제외).
 */
@Entity
@Table(name = "value_trading_cycle_order")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ValueTradingCycleOrder {

    /** 주문 ID. 주문 하나는 회차 하나에만 속하므로 이 값이 키다. */
    @Id
    private Long orderId;

    /** 주문이 속한 {@code ValueTradingCycle}의 ID. */
    @Column(nullable = false)
    private long cycleId;

    /**
     * 주문과 회차를 잇는다.
     *
     * @param orderId 방금 저장한 주문 ID
     * @param cycleId 주문을 낸 회차 ID
     */
    public ValueTradingCycleOrder(long orderId, long cycleId) {
        this.orderId = orderId;
        this.cycleId = cycleId;
    }
}
