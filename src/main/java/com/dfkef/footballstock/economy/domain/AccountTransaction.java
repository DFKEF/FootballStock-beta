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
 * <p>
 * <b>쓰는 곳</b> — 저장은 {@code AccountTransactionService.record}만 한다. 읽기는 내 계좌 거래 기록 조회,
 * 리더보드의 외부 지급액 집계, 보유 종목별 누적 배당, 재생 검사기({@code TransactionReplayVerifier}).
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

    /** 어느 계좌의 변동인가. {@code USER}만 회원 계좌이고 나머지는 시스템 계좌다. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountType accountType;

//    @Column
//    private Long memberId;

    /** 회원 계좌({@code USER}) 행이면 그 회원, 시스템 계좌 행이면 {@code null} — null이 도메인 사실이라 nullable이다. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    private Member member;

//    @Column
//    private Long playerId;

    /** 종목과 관련된 행(주식 이동·배당·봇 자금 등)이면 그 선수. 가입 시드처럼 종목과 무관하면 {@code null}. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id")
    private Player player;

    /** 현금 증감(unit). 들어오면 양수, 나가면 음수. */
    @Column(nullable = false)
    private long cashDelta;

    /** 주식 증감(주). 현금만 움직인 행이면 0. */
    @Column(nullable = false)
    private long shareDelta;

    /** 이 행이 생긴 이유. 한 사건 안에서도 행마다 다를 수 있다(체결 = TRADE 행 + FEE 행). */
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
