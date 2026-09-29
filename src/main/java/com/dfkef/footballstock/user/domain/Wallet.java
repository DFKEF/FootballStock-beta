package com.dfkef.footballstock.user.domain;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원 한 명의 현금 지갑(테이블 {@code wallet}) — 금액은 전부 unit이다({@code 1pt = 1,000 unit}, D22).
 * <p>
 * <b>잔액이 둘인 이유</b> — {@link #balance}(바로 쓸 수 있는 돈)와 {@link #lockedBalance}(매수 주문에 묶어 둔 돈)를 나눠,
 * 이미 주문에 건 돈으로 또 주문하지 못하게 한다. 접수 때 옮기고({@link #reserve}), 체결되면 없애고({@link #settleReserved}),
 * 취소되면 되돌린다({@link #releaseReserved}).
 * 예약은 소유권 이동이 아니므로 회원의 실제 현금은 {@code balance + lockedBalance}다 — 총자산·정합성 검사가 둘을 더한다.
 * <p>
 * <b>바꾸는 곳</b> — 주문({@code OrderService}), 체결 정산({@code TradeSettler}), 배당({@code DividendService}),
 * 가입 시드({@code AuthService}), 봇 초기 자금({@code BotProvisioningService}). setter 없이 아래 메서드로만 바꾼다.
 * 소유권이 움직이는 경우(체결·배당·시드 등)는 호출한 서비스가 같은 트랜잭션에서 거래 기록도 남긴다.
 * <p>
 * 잔액을 바꾸는 경로는 {@code WalletRepository.findWithLockByMemberId}로 행을 잠근 뒤 진행한다(§6.1).
 * {@link #version}은 낙관적 락 비교 실험용으로만 있다(§6.3).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Wallet {

    /** 회원 ID이자 PK — 회원당 지갑이 하나라 별도 ID를 두지 않는다. */
    @Id
    private Long memberId;

    /** 즉시 사용 가능한 잔액(unit). */
    @Column(nullable = false)
    private long balance;

    /** 매수 주문 접수 시 예약된 금액(unit) — {@link #balance}와 별도 관리 (§4.1). */
    @Column(nullable = false)
    private long lockedBalance;

    /** 낙관적 락 비교 실험용 (§6.3) — 체결 경로의 기본 락 전략은 아니다. */
    @Version
    private long version;

    /**
     * 회원 생성 직후 쓸 잔액·예약액 0의 지갑을 만든다.
     * <p>
     * <b>호출하는 곳</b> — {@code AuthService.signup}, {@code BotProvisioningService}. 이어서 {@link #deposit}으로 시작 자금을 넣는다.
     */
    public static Wallet createEmpty(long memberId) {
        Wallet wallet = new Wallet();
        wallet.memberId = memberId;
        return wallet;
    }

    /**
     * 매수 주문 접수 시 금액을 예약한다 — {@link #balance}에서 빼 {@link #lockedBalance}로 옮긴다.
     * <p>
     * 잔액이 모자라면 {@code INSUFFICIENT_BALANCE}로 거절한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService.placeOrder}(매수: 가격 × 수량 + 올림 수수료).
     *
     * @param amount 예약할 금액(unit)
     */
    public void reserve(long amount) {
        requirePositive(amount);
        if(amount > balance) throw new BusinessException(ErrorCode.INSUFFICIENT_BALANCE);

        this.lockedBalance += amount;
        this.balance -= amount;
    }

    /**
     * 예약을 풀어 다시 쓸 수 있게 한다 — {@link #lockedBalance}에서 빼 {@link #balance}로 되돌린다.
     * <p>
     * 주문 취소와, 예약가보다 싸게 체결됐을 때의 차액 환불에 쓴다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService}의 취소 경로들, {@code TradeSettler}(예약한 가격보다 싼 maker 가격에 체결돼 남은 예약액 환불).
     *
     * @param amount 풀어줄 금액(unit)
     */
    public void releaseReserved(long amount) {
        requirePositive(amount);
        if (amount > lockedBalance) {
            throw new IllegalStateException("release amount exceeds locked balance");
        }

        this.lockedBalance -= amount;
        this.balance += amount;
    }

    /**
     * 체결로 실제 지출된 금액을 예약분에서 없앤다 — {@link #lockedBalance}만 줄고
     * {@link #balance}로 돌아오지 않는다. 돈이 상대에게 나간 자리다.
     * <p>
     * <b>호출하는 곳</b> — {@code TradeSettler}: 매수자의 체결 금액과 수수료를 각각 예약분에서 뺀다.
     *
     * @param amount 지출된 금액(unit)
     */
    public void settleReserved(long amount) {
        requirePositive(amount);
        if (amount > lockedBalance) {
            throw new IllegalStateException("settlement amount exceeds locked balance");
        }

        this.lockedBalance -= amount;
    }

    /**
     * 잔액을 늘린다 — 매도 대금, 시드머니, 보너스, 배당.
     * <p>
     * <b>호출하는 곳</b> — {@code TradeSettler}(매도 대금), {@code DividendService}(배당), {@code AuthService}(가입 시드),
     * {@code BotProvisioningService}(봇 초기 자금).
     *
     * @param amount 입금할 금액(unit)
     */
    public void deposit(long amount) {
        requirePositive(amount);
        this.balance += amount;
    }

    /**
     * 예약을 거치지 않고 잔액에서 곧바로 뺀다 — 수수료가 이 경로다.
     * <p>
     * 잔액이 모자라면 {@code INSUFFICIENT_BALANCE}로 거절한다.
     * <p>
     * <b>호출하는 곳</b> — {@code TradeSettler}: 매도자 수수료. 매도자는 돈을 예약해 두지 않았으므로 잔액에서 바로 뺀다.
     *
     * @param amount 출금할 금액(unit)
     */
    public void withdraw(long amount) {
        requirePositive(amount);
        if(amount > balance) throw new BusinessException(ErrorCode.INSUFFICIENT_BALANCE);

        this.balance -= amount;
    }

    /** 0 이하 금액은 호출한 쪽의 계산 실수이므로 조용히 넘기지 않고 막는다. */
    private static void requirePositive(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
    }
}
