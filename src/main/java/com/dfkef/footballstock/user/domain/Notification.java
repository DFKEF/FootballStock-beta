package com.dfkef.footballstock.user.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원 한 명에게 보여 줄 완성된 알림 한 건(테이블 {@code notification}, D47).
 * <p>
 * 제목·본문·금액은 만들 때 확정해 저장하고, 조회할 때 다시 조립하지 않는다.
 * 알림은 화면 편의용 데이터라 회원이 지우면 실제로 삭제한다 — 거래·배당·경기의 원래 기록은 각자의 테이블에 남는다.
 * <p>
 * <b>읽는 곳</b> — {@code NotificationService}(목록·미읽음 수·읽음·삭제). 행은 {@code @Builder} 생성자로 만든다.
 */
@Entity
@Table(name = "notification")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 받는 회원 ID. 연관관계 없이 ID만 둔다. */
    @Column(nullable = false)
    private Long memberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private NotificationType type;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(nullable = false, length = 500)
    private String message;

    /** 체결·배당처럼 금액이 있는 알림의 금액(unit). 금액이 없는 알림이면 {@code null}. */
    private Long amountUnit;

    /** 처음 읽은 시각. 안 읽었으면 {@code null} — 미읽음 수는 이 값이 비어 있는 행을 센다. */
    private Instant readAt;

    @Column(nullable = false)
    private Instant createdAt;

    @Builder
    private Notification(
            Long memberId,
            NotificationType type,
            String title,
            String message,
            Long amountUnit,
            Instant createdAt
    ) {
        this.memberId = memberId;
        this.type = type;
        this.title = title;
        this.message = message;
        this.amountUnit = amountUnit;
        this.createdAt = createdAt;
    }

    /**
     * 처음 읽은 시각만 기록한다. 이미 읽은 알림을 다시 읽어도 기존 시각을 지킨다.
     * <p>
     * <b>호출하는 곳</b> — {@code NotificationService.read}.
     */
    public void markAsRead(Instant readAt) {
        if (this.readAt == null) {
            this.readAt = readAt;
        }
    }
}
