package com.dfkef.footballstock.bot.domain;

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
     * 갈라지지 않는다. (타입 안정성이 필요하면 열거형으로 승격하는 것이 후보 —
     * 현재는 문자열로 두어 스코프를 제한한다.)
     */
    @Column(nullable = false)
    private String strategy;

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
}
