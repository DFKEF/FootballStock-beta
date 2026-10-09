package com.dfkef.footballstock.feed.domain;

import com.dfkef.footballstock.player.domain.Player;
import jakarta.persistence.*;

import java.time.Instant;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 전 provider 공통 정규화 이벤트 (§8.1).
 * <p>
 * {@code UNIQUE(provider, external_event_id)}가 폴링 중복 수신을 멱등하게 걸러낸다 (§5).
 * 정정은 삭제가 아니라 {@link #supersedesEvent}를 가진 새 이벤트로 표현하며, 체인의 말단이
 * 유효 이벤트다 — 그 유효 집합은 <b>타임라인 표시와 봇 반응(D31)에만</b> 쓴다.
 * <b>배당은 이 표를 읽지 않는다</b> (D45): 배당 입력은 {@code player_match_stat}이다.
 * 뉴스 이벤트(D17)는 {@link #fixture}·{@link #minute}가 없다.
 * <p>
 * <b>만드는 곳</b> — {@code EventIngestService.ingest}만 INSERT한다(API-Football·리플레이·수기 provider 공통 입구).
 * <b>읽는 곳</b> — {@code ApiFootballEventProvider}(이전 활성 이벤트와 새 응답 비교), {@code EventIngestService}(중복·정정 대상 조회),
 * {@code BotContextFactory}(정정된 원본을 뺀 이벤트를 봇 노출 이벤트로, 부상·출전 정지·복귀 뉴스를 기대치 보정으로).
 */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"provider", "externalEventId"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PlayerMatchEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String provider;

    /** provider 안에서 재수신해도 변하지 않는 이벤트 키(만드는 규칙은 {@code NormalizedEvent} 설명). {@code provider}와 묶어 UNIQUE다. */
    @Column(nullable = false)
    private String externalEventId;

//    @Column
//    private Long fixtureId;

    /** 이벤트가 속한 경기. 경기와 무관한 뉴스(D17)면 {@code null}. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fixture_id")
    private Fixture fixture;

//    @Column(nullable = false)
//    private Long playerId;

    // provider가 보낸 선수 정보이며, player는 상장 종목과 연결될 때만 채운다.
    @Column
    private Long externalPlayerId;

    // provider가 보낸 경기 당시 팀 번호다. 경기와 무관한 뉴스에는 없다.
    @Column
    private Long externalTeamId;

    @Column
    private String playerName;

    /** 연결된 상장 종목. provider 선수 번호로 찾지 못한 미상장 선수면 {@code null}로 저장한다(D48). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id")
    private Player player;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EventType eventType;

    /** 경기 분. 뉴스면 {@code null}. 추가시간은 별도 컬럼에 저장하지 않는다. */
    @Column
    private Integer minute;

    /** 정정 체인에서의 순번. 원본은 1이고, 정정 이벤트는 대체한 이벤트의 버전 + 1이다. */
    @Column(nullable = false)
    private int version;

//    @Column
//    private Long supersedesEventId;

    /**
     * 이 이벤트가 대체(카드 정정·VAR 취소)하는 이전 이벤트. 원본이면 {@code null}.
     * <p>
     * UNIQUE라 한 이벤트는 한 번만 대체된다. 이 행을 가리키는 이벤트가 없으면 체인 말단 = 유효 이벤트다.
     */
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "supersedes_event_id",
            unique = true
    )
    private PlayerMatchEvent supersedesEvent;

    /**
     * 시스템이 이 이벤트를 수신한 시각.
     * <p>
     * 봇 반응 지연 필터({@code occurredAt <= now - latency})의 기준 시각으로 쓰인다 (D31).
     */
    @Column(nullable = false)
    private Instant receivedAt;

    @Builder
    private PlayerMatchEvent(
            String provider, String externalEventId,
            Fixture fixture, Long externalPlayerId, Long externalTeamId,
            Player player, String playerName,
            EventType eventType, Integer minute,
            int version, PlayerMatchEvent supersedesEvent,
            Instant receivedAt
    ){
        this.provider = provider;
        this.externalEventId = externalEventId;
        this.fixture = fixture;
        this.externalPlayerId = externalPlayerId;
        this.externalTeamId = externalTeamId;
        this.player = player;
        this.playerName = playerName;
        this.eventType = eventType;
        this.minute = minute;
        this.version = version;
        this.supersedesEvent = supersedesEvent;
        this.receivedAt = receivedAt;
    }
}
