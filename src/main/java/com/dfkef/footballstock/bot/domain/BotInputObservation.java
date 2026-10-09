package com.dfkef.footballstock.bot.domain;

import com.dfkef.footballstock.bot.dto.BotDecisionData.Observation;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 판단 상태·고정 의도와 함께 커밋한 입력 관측 기록. 재시작 후 중복 반응을 막는다.
 * <p>
 * <b>왜 있나</b> — 패닉이 본 평점·사건은 원래 메모리에만 기억했다. 재시작하면 그 기억이 사라져 같은 골·같은 평점에
 * 다시 반응한다. "이 봇이 이 입력을 이미 봤다"를 판단과 같은 트랜잭션으로 DB에 남겨, 판단이 커밋됐을 때만 소비된 것으로 본다.
 * <p>
 * <b>만드는 곳</b> — {@code BotDecisionService.saveDecision}(전략이 돌려준 {@code Decision.observations}).
 * <b>읽는 곳</b> — {@code BotContextFactory.create}(이미 본 평점·사건을 다시 노출하지 않는다),
 * {@code BotContextFactory.fixtureObserved}(종료 경기 메모리를 지워도 되는지).
 */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"bot_id", "input_kind", "input_key"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BotInputObservation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 입력을 본 봇 회원 ID. */
    @Column(nullable = false)
    private long botId;

    /** 입력 종류 — {@code EVENT}(경기 사건) 또는 {@code RATING}(라이브 평점). */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private BotObservationType inputKind;

    /** 입력 자연키. 사건은 사건 ID, 평점은 {@code 경기ID:외부선수ID:평점스냅샷ID}. */
    @Column(nullable = false, length = 191)
    private String inputKey;

    /** 입력이 속한 내부 경기 ID. 경기 없는 뉴스는 {@code null}. */
    private Long fixtureId;

    /** 원본 입력을 시스템이 받은 시각. */
    @Column(nullable = false)
    private Instant receivedAt;

    /** 봇 판단이 이 입력을 소비해 커밋한 시각. */
    @Column(nullable = false)
    private Instant observedAt;

    /** BotDecisionService가 판단 트랜잭션 안에서 관측 완료를 기록한다. */
    public BotInputObservation(long botId, Observation observation, Instant now) {
        this.botId = botId;
        inputKind = observation.kind();
        inputKey = observation.key();
        fixtureId = observation.fixtureId();
        receivedAt = observation.receivedAt();
        observedAt = now;
    }
}
