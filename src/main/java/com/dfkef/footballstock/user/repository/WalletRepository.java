package com.dfkef.footballstock.user.repository;

import com.dfkef.footballstock.user.domain.Wallet;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;

/** {@link Wallet} 저장소. 단순 조회는 기본 메서드({@code findById} 등)를, 잔액을 바꿀 때는 잠금 조회를 쓴다. */
public interface WalletRepository extends JpaRepository<Wallet, Long> {

    /** 지정 생명주기 봇의 예약 포함 현금을 한 번에 집계한다. 호출: {@code TransactionReplayVerifier.verify}(은퇴 봇 현금). */
    @Query("""
            select coalesce(sum(wallet.balance + wallet.lockedBalance), 0)
            from Wallet wallet, BotConfig bot
            where wallet.memberId = bot.botId and bot.status = :status
            """)
    long sumBotCashByStatus(@Param("status") BotLifecycleStatus status);

    /**
     * 잔액을 갱신하는 경로는 항상 이 메서드를 거친다 — {@code SELECT ... FOR UPDATE} (§6.1).
     * 여러 지갑을 동시에 잠글 때는 {@code member_id} 오름차순 잠금 규칙을 지켜야
     * 데드락을 피할 수 있다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService}(예약·해제), {@code TradeSettler}(체결 정산), {@code DividendService}(배당 입금).
     *
     * @param memberId 잠글 지갑의 소유자 ID
     * @return 잠긴 지갑, 없으면 빈 값
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Wallet> findWithLockByMemberId(Long memberId);
}
