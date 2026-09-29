package com.dfkef.footballstock.market.domain;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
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
 * <p>
 * 한 행 = 회원 한 명이 선수 한 종목을 가진 상태(복합키 {@code (memberId, playerId)}).
 * 지금 팔 수 있는 {@link #quantity}와 매도 주문에 걸린 {@link #lockedQuantity}로 나눠 가지며,
 * 둘의 합이 실제 보유량이다(배당 스냅샷·총자산 평가도 합계로 본다). 다 팔아도 행은 지우지 않고 수량 0으로 남는다.
 * <p>
 * <b>바꾸는 곳</b> — {@code OrderService}(매도 예약·취소 해제), {@code TradeSettler}(체결 시 매수 증가·매도 차감),
 * {@code BotProvisioningService}(상장 때 시장조성 봇 초기 재고).
 * <b>읽는 곳</b> — {@code HoldingQueryService}(보유 화면), {@code PortfolioValuationService}(총자산),
 * {@code DividendService}(FT 보유 스냅샷), {@code BotContextFactory}(봇 재고).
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

    /** 매도 주문에 걸리지 않아 지금 팔 수 있는 수량. */
    @Column(nullable = false)
    private long quantity;

    /** 매도 주문 접수 시 예약된 수량 — {@link #quantity}와 별도 관리 (§4.1). */
    @Column(nullable = false)
    private long lockedQuantity;

    /**
     * 누적 매수 원가(unit) — 종목별 손익 표시용. 평단가는 저장하지 않고
     * {@code totalCost ÷ (quantity + lockedQuantity)}로 조회 시 계산한다.
     * <p>
     * 평단가 대신 총액을 저장하는 이유: pt가 정수라 매수마다 평단을 다시 나누면
     * 절삭 오차가 원가에 쌓인다(§3.1 부동소수점 금지와 같은 계열). 총액은 표시할 때
     * 한 번만 나누므로 오차가 누적되지 않는다.
     * <p>
     * 유지 규칙({@code TradeSettler}): 매수 시 {@code totalCost += 체결금액}.
     * 매도 시 판 비율만큼 덜어낸다 —
     * {@code totalCost -= totalCost × 매도수량 ÷ 매도 전 전체 보유량}이며,
     * {@code 매도 전 전체 보유량 = quantity + lockedQuantity}다. 괄호 없이 곱셈을
     * 먼저 하는 것이 계약이다 — 먼저 나누면 부분 매도에서 0으로 잘린다.
     * 매수 로트를 따로 쌓지 않는 평균원가법이라 이 방식이 유일하게 일관적이다.
     */
    @Column(nullable = false)
    private long totalCost;

    /** JPA 낙관적 락 버전 — 행을 고칠 때마다 자동으로 오르고, 같은 행을 동시에 고치면 뒤늦은 커밋이 실패한다. */
    @Version
    private long version;

    /**
     * 첫 매수 체결 시 사용할 수량·원가 0의 빈 보유 행을 만든다.
     * <p>
     * <b>호출하는 곳</b> — {@code TradeSettler.settle}(매수자에게 보유 행이 없을 때), {@code BotProvisioningService.provision}(시장조성 봇 초기 재고).
     */
    public static Holding createEmpty(long memberId, long playerId) {
        Holding holding = new Holding();
        holding.memberId = memberId;
        holding.playerId = playerId;
        return holding;
    }

    /**
     * 매도 주문 접수 시 수량을 예약한다 — {@link #quantity}에서 빼 {@link #lockedQuantity}로 옮긴다.
     * <p>
     * 보유가 모자라면 {@code INSUFFICIENT_HOLDING}으로 거절한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService.placeOrder}(매도 주문 접수).
     *
     * @param quantity 예약할 수량
     */
    public void reserve(long quantity) {
        requirePositive(quantity);
        if(quantity > this.quantity) throw new BusinessException(ErrorCode.INSUFFICIENT_HOLDING);

        this.lockedQuantity += quantity;
        this.quantity -= quantity;
    }

    /**
     * 예약을 풀어 다시 팔 수 있게 한다 — 주문 취소 경로.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService}의 취소 경로({@code cancelOrder}·{@code modifyOrder}·{@code cancelActiveOrders}·{@code cancelActiveBotOrders}).
     *
     * @param quantity 풀어줄 수량
     */
    public void releaseReserved(long quantity) {
        requirePositive(quantity);
        if (quantity > this.lockedQuantity) {
            throw new IllegalStateException("release quantity exceeds locked quantity");
        }

        this.lockedQuantity -= quantity;
        this.quantity += quantity;
    }

    /**
     * 매수 체결 — 수량과 누적 원가를 함께 늘린다.
     * <p>
     * 둘을 따로 열지 않는 이유: 평균원가법은 수량과 {@link #totalCost}가 항상 같이
     * 움직여야 성립한다. 한쪽만 부를 수 있으면 평단가가 조용히 틀어진다.
     * <p>
     * <b>호출하는 곳</b> — {@code TradeSettler.settle}(매수 체결), {@code BotProvisioningService.provision}(시장조성 봇 초기 재고, 원가 0).
     *
     * @param quantity 늘어난 수량
     * @param cost     그 수량의 체결 금액(unit)
     */
    public void addBought(long quantity, long cost) {
        requirePositive(quantity);
        if (cost < 0) {
            throw new IllegalArgumentException("cost must not be negative");
        }

        this.quantity += quantity;
        this.totalCost += cost;
    }

    /**
     * 매도 체결 — 예약분에서 수량을 없애고 판 비율만큼 원가를 덜어낸다.
     * <p>
     * 원가 차감식은 이 클래스 {@link #totalCost} 설명의 유지 규칙을 따른다:
     * {@code totalCost -= totalCost × 매도수량 ÷ 매도 전 전체 보유량}이며,
     * {@code 매도 전 전체 보유량 = quantity + lockedQuantity}다. 괄호 없이 곱셈을
     * 먼저 하는 것이 계약이다 — 먼저 나누면 부분 매도에서 0으로 잘린다.
     * <p>
     * <b>호출하는 곳</b> — {@code TradeSettler.settle}. 돌려준 원가는 {@code Trade.sellerCostBasisUnit}에 기록된다.
     *
     * @param quantity 팔린 수량
     * @return 이번 매도에서 차감한 원가(unit)
     */
    public long removeSold(long quantity) {
        requirePositive(quantity);
        if (quantity > this.lockedQuantity) {
            throw new IllegalStateException("sold quantity exceeds locked quantity");
        }

        long ownedBefore = this.quantity + this.lockedQuantity;
        // 판 비율만큼의 원가(내림). 곱셈을 먼저 해야 부분 매도에서 0으로 잘리지 않는다.
        long removedCost = this.totalCost * quantity / ownedBefore;

        this.totalCost -= removedCost;
        this.lockedQuantity -= quantity;

        return removedCost;
    }

    private static void requirePositive(long quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
    }
}
