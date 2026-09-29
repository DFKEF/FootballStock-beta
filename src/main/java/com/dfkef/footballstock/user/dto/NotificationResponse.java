package com.dfkef.footballstock.user.dto;

import java.time.Instant;

/**
 * 회원에게 저장된 알림 한 건의 조회 응답 (D47).
 * <p>
 * <b>만드는 곳</b> — {@code NotificationService.toResponse}. <b>쓰는 곳</b> — {@code GET /api/notifications}.
 * {@code type}은 {@code NotificationType} 이름 문자열이다.
 *
 * @param id 알림 ID
 * @param type 알림 유형
 * @param title 알림 제목
 * @param message 알림 본문
 * @param amountUnit 금액이 있는 알림의 금액(unit)
 * @param readAt 최초 읽음 시각. 미읽음이면 null
 * @param createdAt 알림 생성 시각
 */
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
