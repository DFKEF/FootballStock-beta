package com.dfkef.footballstock.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 보유량. {@link com.dfkef.footballstock.user.domain.Wallet}과 정산 쌍이지만
 * "예약·체결의 대상"이라는 이유로 market 패키지에 둔다 (D40).
 */
@Entity
@IdClass(HoldingId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Holding {

    @Id
    private Long memberId;

    @Id
    private Long playerId;

    @Column(nullable = false)
    private long quantity;

    /** 매도 주문 접수 시 예약된 수량 — {@link #quantity}와 별도 관리 (§4.1). */
    @Column(nullable = false)
    private long lockedQuantity;

    /**
     * 누적 매수 원가(unit) — 종목별 손익 표시용. 평단가는 저장하지 않고
     * {@code totalCost ÷ quantity}로 조회 시 계산한다.
     * <p>
     * 평단가 대신 총액을 저장하는 이유: pt가 정수라 매수마다 평단을 다시 나누면
     * 절삭 오차가 원가에 쌓인다(§3.1 부동소수점 금지와 같은 계열). 총액은 표시할 때
     * 한 번만 나누므로 오차가 누적되지 않는다.
     * <p>
     * 유지 규칙({@code TradeSettler}): 매수 시 {@code totalCost += 체결금액}.
     * 매도 시 판 비율만큼 덜어낸다 —
     * {@code totalCost -= totalCost × (매도수량 ÷ 매도 전 quantity)}.
     * 매수 로트를 따로 쌓지 않는 평균원가법이라 이 방식이 유일하게 일관적이다.
     */
    @Column(nullable = false)
    private long totalCost;

    @Version
    private long version;
}
