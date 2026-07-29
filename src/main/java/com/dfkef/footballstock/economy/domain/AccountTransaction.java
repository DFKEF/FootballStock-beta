package com.dfkef.footballstock.economy.domain;

import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import jakarta.persistence.*;

import java.time.Instant;

import lombok.*;

/**
 * 돈과 주식이 움직인 기록 한 줄 — 은행 통장의 거래내역에 해당한다 (§4.3).
 * <p>
 * 잔액({@code Wallet.balance})은 이 기록들을 합산한 결과일 뿐이고, 진실은 여기에 있다.
 * <p>
 * <b>한 사건 = 여러 줄, 합은 0.</b> 하나의 경제 사건은 같은 {@link #groupId}를 공유하는
 * 여러 행으로 기록되며, 그 그룹 안에서 {@code Σcash_delta = 0}이고
 * {@code Σshare_delta = 0}이어야 한다 (복식부기, D24). 예를 들어 12,000pt 체결은
 * "매수자 −12,030,000 / 매도자 +11,970,000 / FEE_SINK +60,000" 세 줄이고 합이 0이다.
 * 코드 버그로 돈이 새면 합이 0이 아니게 되어 {@code TransactionReplayVerifier}에 잡힌다.
 * <p>
 * <b>append-only.</b> {@code INSERT}만 허용하고 {@code UPDATE}·{@code DELETE}는 Flyway가
 * 정의한 DB 트리거로 차단한다. 잘못 기록했으면 그 행을 고치는 게 아니라 반대 방향 행을
 * 새로 추가한다 — 과거를 고칠 수 있으면 "합이 0" 검산 자체가 무의미해지기 때문이다.
 * <p>
 * 금액은 전부 unit이다 (D22).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 영수증 번호 역할 — "이 여러 줄이 한 사건"이라는 묶음 표시.
     * {@code AccountTransactionService.record()} 호출 1번마다 하나 발급되며,
     * 검산({@code GROUP BY group_id HAVING SUM <> 0})의 묶음 단위가 된다.
     */
    @Column(nullable = false)
    private String groupId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountType accountType;

//    @Column
//    private Long memberId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    private Member member;

//    @Column
//    private Long playerId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id")
    private Player player;

    @Column(nullable = false)
    private long cashDelta;

    @Column(nullable = false)
    private long shareDelta;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransactionReason reason;

    /** 사건 원본 참조 (trade.id, dividend_payout.id 등). 원본이 없는 사건(SEED 등)은 null. */
    @Column
    private Long refId;

    @Column(nullable = false)
    private Instant createdAt;

    @Builder
    private AccountTransaction(
            String groupId,
            AccountType accountType,
            Member member,
            Player player,
            long cashDelta,
            long shareDelta,
            TransactionReason reason,
            Long refId,
            Instant createdAt
    ) {
        this.groupId = groupId;
        this.accountType = accountType;
        this.member = member;
        this.player = player;
        this.cashDelta = cashDelta;
        this.shareDelta = shareDelta;
        this.reason = reason;
        this.refId = refId;
        this.createdAt = createdAt;
    }
}
