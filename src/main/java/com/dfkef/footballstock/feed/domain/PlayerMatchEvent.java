package com.dfkef.footballstock.feed.domain;

import com.dfkef.footballstock.player.domain.Player;
import jakarta.persistence.*;

import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 전 provider 공통 정규화 이벤트 (§8.1).
 * <p>
 * {@code UNIQUE(provider, external_event_id)}가 폴링 중복 수신을 멱등하게 걸러낸다 (§5).
 * 정정은 삭제가 아니라 {@link #supersedesEvent}를 가진 새 이벤트로 표현하며,
 * 배당은 그 체인의 말단(유효 이벤트 집합)으로 계산한다. 뉴스 이벤트(D17)는
 * {@link #fixture}·{@link #minute}가 없다.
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

    @Column(nullable = false)
    private String externalEventId;

//    @Column
//    private Long fixtureId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fixture_id")
    private Fixture fixture;

//    @Column(nullable = false)
//    private Long playerId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "player_id", nullable = false)
    private Player player;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EventType eventType;

    @Column
    private Integer minute;

    @Column(nullable = false)
    private int version;

//    @Column
//    private Long supersedesEventId;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "supersedes_event_id",
            unique = true
    )
    private PlayerMatchEvent supersedesEvent;

    /** RATING 값 등 이벤트별 페이로드 — JSON 문자열. */
    @Column(columnDefinition = "json")
    private String rawPayload;

    /**
     * 시스템이 이 이벤트를 수신한 시각.
     * <p>
     * 봇 반응 지연 필터({@code occurredAt <= now - latency})의 기준 시각으로 쓰인다 (D31).
     */
    @Column(nullable = false)
    private Instant receivedAt;
}
