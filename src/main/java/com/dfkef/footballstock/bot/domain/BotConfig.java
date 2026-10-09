package com.dfkef.footballstock.bot.domain;

import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 봇 개성 레이어 (테이블 {@code bot_config}) — D30 3겹 분리 중 <b>③ 개성</b>.
 * <p>
 * 봇을 늘릴 때 클래스가 아니라 이 테이블의 행을 추가한다:
 * ① 돈 = {@code member} + {@code wallet}, ② 행동 = {@code BotStrategy} 구현,
 * ③ 개성 = 이 행.
 * <p>
 * 매핑 주의(§3.2): {@code BotEngine}이 매 틱 활성 봇을 순회하며 이 행을 읽는다.
 * 순회 루프에서 {@code getPlayer()}·{@code getMember()}를 지연 로딩으로 타면 봇
 * 수만큼 N+1이 된다 — 로딩은 fetch join 또는 명시적 리포지토리 조회로 한다.
 * <p>
 * <b>만드는 곳</b> — {@code BotSetupService.setupBots}(선수 상장 때 종목당 41행: 시장조성 1 + 방향성 40).
 * <b>읽는 곳</b> — {@code BotEngine.tick}(활성 봇 순회), {@code BotContextFactory}(전략 파라미터·담당 종목),
 * {@code LeaderboardService}(시장조성 봇 제외 판정).
 * <b>바꾸는 곳</b> — {@code BotEngine}(LOW 종목에서 재고가 빈 봇을 {@link #retire}).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BotConfig {

    /**
     * PK 겸 FK(member) — 봇 계정 자체가 키다.
     * <p>
     * {@link #member}와 <b>공유 PK</b>다: {@code @MapsId}가 member의 id를 이
     * {@code botId} 컬럼으로 그대로 쓰게 한다 (Wallet의 memberId=PK 패턴과 같은 꼴).
     */
    @Id
    private Long botId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bot_id")
    private Member member;

    /**
     * 이 봇이 담당하는 종목 — 봇 1 : 종목 1 (MVP 규칙).
     * <p>
     * {@code BotContext}가 기준가·재고를 읽으려면 대상 종목이 정해져 있어야 한다.
     * 한 종목에 여러 봇(MM + 전략봇들)이 붙을 수 있으므로 {@code @ManyToOne}이다.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id", nullable = false)
    private Player player;

    /**
     * 전략 종류 — {@code VALUE} / {@code MOMENTUM} / {@code PANIC} / {@code MM}.
     * <p>
     * 시장조성 봇 구분과 리더보드 제외 판정의 근거다 (D44). {@code role=BOT}만으로는
     * 갈라지지 않는다. 네 전략을 열거형으로 구분하고 DB에는 기존 전략 이름을 저장한다.
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BotStrategyType strategy;

    /** 개별 봇 생명주기 — {@code Player.botIntensity}와 직교한다. 기본값 {@code ACTIVE}. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BotLifecycleStatus status;

    /** 활성화·은퇴 상태가 마지막으로 바뀐 시각. 주입된 {@code Clock}으로 세팅 (§3.5). */
    @Column(nullable = false)
    private Instant statusChangedAt;

    /** 성향 파라미터 JSON — {@code halfSpread}·{@code quoteSize}·{@code alpha} 등 (BOT-DESIGN §3). */
    @Column(nullable = false, columnDefinition = "json")
    private String params;

    /**
     * LOW 드레인으로 재고를 다 뺀 봇을 순회 대상에서 내린다 (D43 / SCENARIOS S13).
     * <p>
     * 계좌·잔금·거래 기록은 그대로 둔다 — 회수하려면 매칭 엔진을 거치지 않는 특수 이체가
     * 필요한데 그 경로를 만들지 않기로 했다. 재활성화는 {@code ACTIVE}로 되돌리면 되고
     * 시드를 다시 주지 않는다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotEngine.tick}(LOW 종목에서 주문을 취소한 뒤 재고가 0일 때).
     *
     * @param statusChangedAt 은퇴 시각 — 주입된 {@code Clock}에서 온 값
     */
    public void retire(Instant statusChangedAt) {
        this.status = BotLifecycleStatus.RETIRED;
        this.statusChangedAt = statusChangedAt;
    }

    /**
     * 기간 설정과 최초 주문 관리 전환을 저장한다. 계정·시드·생명주기는 바꾸지 않는다.
     * <b>호출하는 곳</b> — {@code BotOrderService.initializeBotOrderManagement}(모멘텀 {@code horizon} 배정, {@code signalManagementStartedAt} 기록).
     */
    public void recordParams(String params) {
        this.params = params;
    }

    /**
     * 활성 봇 계정의 전략·대상 종목·개성 파라미터를 함께 만든다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotSetupService.setupBots}.
     *
     * @param member 봇으로 사용할 회원 계정
     * @param player 이 봇이 담당할 선수 종목
     * @param strategy 사용할 전략 종류
     * @param params 전략이 읽을 JSON 파라미터
     * @param statusChangedAt 활성 상태가 시작된 시각
     * @return 활성 상태로 생성한 봇 설정
     */
    public static BotConfig create(
            Member member,
            Player player,
            BotStrategyType strategy,
            String params,
            Instant statusChangedAt
    ) {
        BotConfig botConfig = new BotConfig();
        botConfig.member = member;
        botConfig.player = player;
        botConfig.strategy = strategy;
        botConfig.status = BotLifecycleStatus.ACTIVE;
        botConfig.statusChangedAt = statusChangedAt;
        botConfig.params = params;
        return botConfig;
    }
}
