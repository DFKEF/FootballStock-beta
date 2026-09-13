package com.dfkef.footballstock.user.dto;

import java.time.Instant;

/** 인증된 회원에게 반환하는 계정 정보. */
public final class AuthResponse {

    private AuthResponse() {
    }

    /**
     * 내 정보 화면 응답.
     *
     * @param id 회원 ID
     * @param email 로그인 이메일
     * @param nickname 표시 이름
     * @param role 회원 역할
     * @param profileImgURL 프로필 이미지 주소. 등록 전이면 {@code null}
     * @param createdAt 가입 시각
     */
    public record MyInfo(
            long id,
            String email,
            String nickname,
            String role,
            String profileImgURL,
            Instant createdAt
    ) {
    }
}
