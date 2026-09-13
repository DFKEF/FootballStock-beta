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

/** 회원 알림 한 건과 읽음 시각을 보존한다 (D47). */
@Entity
@Table(name = "notification")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long memberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private NotificationType type;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(nullable = false, length = 500)
    private String message;

    private Long amountUnit;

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

    /** 처음 읽은 시각을 기록한다. 이미 읽은 알림은 기존 시각을 보존한다. */
    public void markAsRead(Instant readAt) {
        if (this.readAt == null) {
            this.readAt = readAt;
        }
    }
}
