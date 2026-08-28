package com.dfkef.footballstock.user.dto;

import java.time.Instant;

/** 회원에게 저장된 알림 한 건의 조회 응답 (D47). */
public record NotificationResponse(
        long id,
        String type,
        String title,
        String message,
        Long amountUnit,
        Instant readAt,
        Instant createdAt
) {
}
