package com.dfkef.footballstock.bot.domain;

import com.dfkef.footballstock.bot.dto.BotDecisionData.Signal;
import com.dfkef.footballstock.market.domain.OrderSide;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 저장한 고정 주문 의도와 실제 주문 연결. 확정 거절된 근거는 다시 접수하지 않는다.
 * <p>
 * <b>왜 있나</b> — 모멘텀·패닉은 판단(어떤 근거로 몇 주를 얼마에)과 실제 접수를 다른 트랜잭션으로 나눈다(BOT-DESIGN §7.4).
 * 판단을 먼저 이 행으로 고정해 두면, 접수가 기술적으로 실패해도 같은 가격·예산·수량으로 다시 시도할 수 있고,
 * 이미 쓴 근거(같은 골·같은 굴곡)로 예산이 다시 배정되지 않는다. orders 테이블에 전략 전용 칸을 두지 않으려는 연결 표이기도 하다.
 * <p>
 * <b>상태 흐름</b> — {@code PENDING} → (매칭 전 {@link #link}) → {@link #placed} = {@code PLACED}.
 * 접수 불가 확정이면 {@link #reject} = {@code REJECTED}, 근거가 사라지면 {@link #invalidate} = {@code INVALIDATED}.
 * 처음부터 주문을 내지 않기로 한 기회는 {@code SKIPPED}로 만들어 같은 근거를 다시 쓰지 못하게 한다.
 * <p>
 * <b>만드는 곳</b> — {@code BotDecisionService.saveDecision}. <b>바꾸는 곳</b> — {@code BotOrderService.submitBotSignal}
 * (연결·접수·거절), {@code BotDecisionService.saveDecision}·{@code cancelActiveOrders}·{@code cancelActiveBotOrders}(무효화).
 * <b>읽는 곳</b> — {@code BotContextFactory.loadSignals}(전략 입력으로 복구).
 */
@Entity
@Table(uniqueConstraints = {
        @UniqueConstraint(columnNames = {"bot_id", "signal_key"}),
        @UniqueConstraint(columnNames = "order_id")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BotOrderSignal {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 의도를 낸 봇 회원 ID. */
    @Column(nullable = false)
    private long botId;

    /** 대상 종목(선수) ID. */
    @Column(nullable = false)
    private long playerId;

    /** {@code MOMENTUM} 또는 {@code PANIC}. 접수 때 패닉만 방향별 3건 한도·거절 종료를 적용한다. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private BotStrategyType strategy;

    /** 봇 안에서 유일한 근거 키 — 예: {@code MOMENTUM:MIN_1:굴곡시각…}, {@code PANIC:EVENT:사건ID…}, {@code PANIC:RATING:경기:스냅샷}. */
    @Column(nullable = false, length = 191)
    private String signalKey;

    /** 패닉 근거의 경기 ID. 모멘텀·경기 없는 뉴스는 {@code null}. */
    private Long fixtureId;

    /** 고정 방향. 전략이 주문 없이 생략한 근거(SKIPPED)는 {@code null}. */
    @Enumerated(EnumType.STRING)
    @Column(length = 4)
    private OrderSide side;

    /** 고정 지정가(pt). 전략이 주문 없이 생략한 근거는 {@code null}. */
    private Long pricePt;

    /** 고정 수량(주). LOW 배율을 적용한 뒤의 값이다. */
    private Long quantity;

    /** 매수의 고정 최대 예산(unit). 접수 때 이 금액을 넘으면 거절한다. 매도는 0. */
    @Column(nullable = false)
    private long budgetUnit;

    /** 처리 상태. 실제 체결 여부는 연결 주문({@code orders})에서 읽는다. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private BotOrderSignalStatus status;

    /** 연결된 주문 ID. 주문 저장 직후 매칭 전에 채운다. 미접수면 {@code null}. */
    private Long orderId;

    /** SKIPPED·REJECTED·INVALIDATED가 된 이유. */
    @Enumerated(EnumType.STRING)
    @Column(length = 80)
    private BotDecisionReason endReason;

    /**
     * 판단 당시의 {@code Signal} 전체(원래 근거 포함) JSON. 근거 재검증에 쓴다.
     * <p>DB 칸 이름은 스키마의 예전 이름({@code evidence})이다.
     */
    @Column(name = "evidence", nullable = false, columnDefinition = "json")
    private String signalDataJson;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    /**
     * BotDecisionService가 주문 서비스의 판단 트랜잭션에 참여해 고정 가격·예산·수량과 원래 근거를 저장한다.
     * <p>
     * 새 근거는 {@code PENDING}(접수할 것) 또는 {@code SKIPPED}(기회만 소비)로만 시작한다. 그 밖의 상태면 실패한다.
     * <b>호출하는 곳</b> — {@code BotDecisionService.saveDecision}(같은 봇·근거 키가 아직 없을 때만).
     *
     * @param signal LOW 배율까지 적용한 고정 의도
     * @param signalDataJson {@code signal}을 그대로 직렬화한 JSON
     */
    public static BotOrderSignal create(long botId, long playerId, BotStrategyType strategy,
                                        Signal signal, String signalDataJson, Instant now) {
        BotOrderSignal result = new BotOrderSignal();

        /*
            1단계: 누구의 어떤 근거인지 채운다.
                  경기 ID는 패닉 근거에만 있다
         */
        result.botId = botId;
        result.playerId = playerId;
        result.strategy = strategy;
        result.signalKey = signal.key();
        result.fixtureId = signal.panicBasis() == null ? null : signal.panicBasis().fixtureId();

        /*
            2단계: 고정 방향·가격·수량·예산을 채운다.
                  주문 없이 생략한 근거는 의도가 없어 방향·가격·수량이 비어 있다
         */
        if (signal.intent() != null) {
            result.side = signal.intent().side();
            result.pricePt = signal.intent().price();
            result.quantity = signal.intent().quantity();
        }
        result.budgetUnit = signal.budgetUnit();

        /*
            3단계: 새 근거는 PENDING(접수할 것)이나 SKIPPED(기회만 소비)로만 시작한다
         */
        result.status = signal.status();
        if (result.status != BotOrderSignalStatus.PENDING && result.status != BotOrderSignalStatus.SKIPPED) {
            throw new IllegalArgumentException("new signal must be pending or skipped");
        }

        /*
            4단계: 종료 사유와 원래 판단 JSON, 시각을 남긴다
         */
        result.endReason = signal.reason();
        result.signalDataJson = signalDataJson;
        result.createdAt = now;
        result.updatedAt = now;

        return result;
    }

    /**
     * 매칭 전에 연결을 기록한다. 종료 근거의 재접수는 허용하지 않는다.
     * <p>
     * 매칭 중 바로 체결돼도 "이 주문이 이 근거의 것"이 이미 남아 있게 하려고 매칭 전에 부른다.
     * <b>호출하는 곳</b> — {@code BotOrderService.submitBotSignal}이 {@code OrderService.placeOrder}에 넘기는 {@code beforeMatch}.
     */
    public void link(long orderId, Instant now) {
        if (status != BotOrderSignalStatus.PENDING || this.orderId != null) {
            throw new IllegalStateException("only an unlinked pending signal can be linked");
        }

        this.orderId = orderId;
        updatedAt = now;
    }

    /**
     * 접수·매칭 성공을 주문 연결과 함께 커밋한다.
     * <b>호출하는 곳</b> — {@code BotOrderService.submitBotSignal}(접수 직후, 또는 응답 유실 뒤 연결 주문이 확인됐을 때).
     */
    public void placed(Instant now) {
        if (status != BotOrderSignalStatus.PENDING || orderId == null) {
            throw new IllegalStateException("a placed signal must have its order connection");
        }

        status = BotOrderSignalStatus.PLACED;
        updatedAt = now;
    }

    /**
     * 정상 접수 거절을 종료 상태로 남긴다. 예약·주문 변경 전 호출한다.
     * <p>
     * 한 번 거절된 근거는 조건이 좋아지거나 재기동해도 되살리지 않는다(BOT-DESIGN §7.4).
     * <b>호출하는 곳</b> — {@code BotOrderService.submitBotSignal}. 패닉만 해당한다(방향별 3건 초과, 접수 검사 거절).
     * 모멘텀은 접수 검사에서 거절돼도 PENDING으로 남는다.
     */
    public void reject(BotDecisionReason reason, Instant now) {
        if (status != BotOrderSignalStatus.PENDING || orderId != null) {
            throw new IllegalStateException("only an unsubmitted pending signal can be rejected");
        }

        status = BotOrderSignalStatus.REJECTED;
        endReason = reason;
        updatedAt = now;
    }

    /**
     * 근거가 사라진 미접수 의도나 기존 주문 잔량의 관리를 끝낸다.
     * <p>
     * 이미 끝난 상태(REJECTED·SKIPPED·INVALIDATED)는 그대로 둔다. PLACED도 무효화하지만 주문 잔량 취소는 호출부가 따로 한다.
     * <b>호출하는 곳</b> — {@code BotDecisionService.saveDecision}(전략의 INVALIDATED 판단), {@code submitBotSignal}(비상장 종목),
     * {@code cancelActiveOrders}·{@code cancelActiveBotOrders}(봇 정지).
     */
    public void invalidate(BotDecisionReason reason, Instant now) {
        if (status == BotOrderSignalStatus.REJECTED || status == BotOrderSignalStatus.SKIPPED
                || status == BotOrderSignalStatus.INVALIDATED) {
            return;
        }

        status = BotOrderSignalStatus.INVALIDATED;
        endReason = reason;
        updatedAt = now;
    }
}
