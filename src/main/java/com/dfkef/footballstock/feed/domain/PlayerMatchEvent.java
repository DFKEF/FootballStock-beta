package com.dfkef.footballstock.feed.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 전 provider 공통 정규화 이벤트 (§8.1).
 * UNIQUE(provider, external_event_id) — 폴링 중복 수신 멱등 처리 (§5).
 * 정정은 삭제가 아니라 supersedesEventId를 가진 새 이벤트 — 배당은 체인 말단(유효 집합)으로 계산.
 * 뉴스 이벤트(D17)는 fixtureId/minute 없음.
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

    private Long fixtureId;

    @Column(nullable = false)
    private Long playerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EventType eventType;

    private Integer minute;

    @Column(nullable = false)
    private int version;

    private Long supersedesEventId;

    /** RATING 값 등 이벤트별 페이로드 — JSON 문자열. */
    @Column(columnDefinition = "json")
    private String rawPayload;

    /** D31 — 봇 반응 지연 필터(occurredAt ≤ now−latency)의 기준 시각. */
    @Column(nullable = false)
    private Instant receivedAt;
}
