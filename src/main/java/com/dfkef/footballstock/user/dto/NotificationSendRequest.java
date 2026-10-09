package com.dfkef.footballstock.user.dto;

import com.dfkef.footballstock.user.domain.NotificationTargetType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 관리자 공지. 대상 범위에 필요한 ID만 함께 제공한다.
 * <p>{@code ALL}은 ID 없이, {@code HOLDERS}는 선수 ID만, {@code MEMBER}는 회원 ID만 받는다.
 * <b>받는 곳</b>: {@code NotificationController.send} → {@code NotificationService.send}.
 */
public record NotificationSendRequest(
        @NotNull NotificationTargetType targetType,
        @Positive Long memberId,
        @Positive Long playerId,
        @NotBlank @Size(max = 100) String title,
        @NotBlank @Size(max = 500) String message) {
    /** 대상별 필수 ID와 불필요한 ID를 검증한다. */
    @AssertTrue(message = "알림 대상에 맞는 회원 또는 선수 ID를 입력해 주세요.")
    public boolean isTargetValid() {
        if (targetType == null) {
            return true;
        }
        return switch (targetType) {
            case ALL -> memberId == null && playerId == null;
            case HOLDERS -> playerId != null && memberId == null;
            case MEMBER -> memberId != null && playerId == null;
        };
    }
}
