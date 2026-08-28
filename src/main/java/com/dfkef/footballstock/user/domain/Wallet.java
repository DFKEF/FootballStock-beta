package com.dfkef.footballstock.user.domain;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 지갑 — 금액은 전부 unit이다 ({@code 1pt = 1,000 unit}, D22).
 * <p>
 * 체결 경로는 기본적으로 비관적 락({@code SELECT ... FOR UPDATE})을 쓴다 (§6.1).
 * {@link #version}은 낙관적 락 비교 실험용으로만 존재한다 (§6.3).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Wallet {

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

    /** 회원 생성 직후 사용할 잔액·예약액 0의 지갑을 만든다. */
    public static Wallet createEmpty(long memberId) {
        Wallet wallet = new Wallet();
        wallet.memberId = memberId;
        return wallet;
    }

    /**
     * 매수 주문 접수 시 금액을 예약한다 — {@link #balance}에서 빼 {@link #lockedBalance}로 옮긴다.
     * <p>
     * 잔액이 모자라면 {@code INSUFFICIENT_BALANCE}로 거절한다.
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
     *
     * @param amount 출금할 금액(unit)
     */
    public void withdraw(long amount) {
        requirePositive(amount);
        if(amount > balance) throw new BusinessException(ErrorCode.INSUFFICIENT_BALANCE);

        this.balance -= amount;
    }

    private static void requirePositive(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
    }
}
