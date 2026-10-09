package com.dfkef.footballstock.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 내 정보 변경 요청({@code POST /api/auth/my}).
 * <p>Controller에서 길이를 검증하고, {@code AuthService.updateMyInfo}에서 중복을 확인한다.
 *
 * @param nickname 화면 표시 이름(최대 20자, 중복 불가)
 */
public record MyInfoUpdateRequest(@NotBlank @Size(max = 20) String nickname) {
}
