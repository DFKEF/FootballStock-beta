package com.dfkef.footballstock.user.dto;

/**
 * 프로필 이미지 업로드 응답.
 * <p>
 * <b>만드는 곳</b> — {@code ProfileImageService.upload}. Config의 공개 서버 주소와 회원 ID로 만든다.
 *
 * @param profileImageUrl 회원 ID로 현재 사진을 조회하는 공개 주소. 실제 파일명은 포함하지 않는다.
 */
public record ProfileImageResponse(String profileImageUrl) {
}
