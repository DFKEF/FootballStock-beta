package com.dfkef.footballstock.user.dto;

/**
 * 프로필 이미지 업로드 응답.
 * <p>
 * <b>만드는 곳</b> — {@code ProfileImageService.upload}. 저장소가 정해지기 전이라 값은 설정값 {@code file.profile-img}다.
 *
 * @param profileImageUrl 현재 설정된 프로필 이미지 주소
 */
public record ProfileImageResponse(String profileImageUrl) {
}
