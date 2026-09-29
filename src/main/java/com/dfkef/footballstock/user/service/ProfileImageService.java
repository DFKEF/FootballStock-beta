package com.dfkef.footballstock.user.service;

import static com.dfkef.footballstock.global.error.ErrorCode.INVALID_PROFILE_IMAGE;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.dto.ProfileImageResponse;
import com.dfkef.footballstock.user.repository.MemberRepository;
import java.io.IOException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 프로필 이미지 파일을 검증하고 회원의 이미지 주소를 바꾼다.
 * <p>
 * <b>호출하는 곳</b> — {@code AuthController.uploadProfileImage}.
 * 이미지 저장소가 아직 정해지지 않아 파일 내용은 검증에만 쓰고 저장하지 않는다. 주소에는 설정값 {@code file.profile-img}를 넣는다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProfileImageService {

    private static final long MAX_PROFILE_IMAGE_BYTES = 5L * 1024 * 1024;

    private final MemberRepository memberRepository;

    /** 회원에게 기록할 이미지 주소. 저장소가 정해지기 전까지는 설정 파일의 고정값이다. */
    @Value("${file.profile-img}")
    private String profileImageURL;

    /**
     * JPEG 또는 PNG 파일을 검증하고 회원의 프로필 이미지 주소를 바꾼다.
     * <p>
     * 실제 이미지 저장소가 정해지기 전까지 주소는 {@code file.profile-img}의
     * {@code /unknown} 값을 사용한다. 파일명과 저장 경로는 이 단계에서 확정하지 않는다.
     *
     * @param memberId 프로필 이미지를 바꿀 회원 ID
     * @param file 최대 5MB의 JPEG 또는 PNG 파일
     * @return 현재 설정된 프로필 이미지 주소
     */
    @Transactional
    public ProfileImageResponse upload(long memberId, MultipartFile file) {
        // 업로드 경계에서 파일 크기와 JPEG·PNG 헤더를 검증한다.
        byte[] imageBytes = readImageBytes(file);
        validateImageFormat(imageBytes);

        // 인증된 회원의 프로필 이미지 주소를 현재 미정 값으로 갱신한다.
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new IllegalStateException("Authenticated member not found: " + memberId));
        member.changeProfileImgURL(profileImageURL);
        log.info("Profile image updated. memberId={}, imageBytes={}", memberId, imageBytes.length);
        return new ProfileImageResponse(profileImageURL);
    }

    /** 파일이 없거나 비었거나 5MB를 넘으면 {@code INVALID_PROFILE_IMAGE}. 파일 읽기 자체가 실패하면 서버 오류로 던진다. */
    private byte[] readImageBytes(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_PROFILE_IMAGE_BYTES) {
            throw new BusinessException(INVALID_PROFILE_IMAGE);
        }

        try {
            return file.getBytes();
        } catch (IOException exception) {
            log.error("Failed to read profile image. fileSize={}", file.getSize(), exception);
            throw new IllegalStateException("Failed to read profile image", exception);
        }
    }

    /** 파일 이름·Content-Type 대신 파일 앞 바이트(시그니처)로 JPEG·PNG를 판별한다 — 확장자만 바꾼 파일을 거르기 위해서다. */
    private void validateImageFormat(byte[] imageBytes) {
        if (!isJpeg(imageBytes) && !isPng(imageBytes)) {
            throw new BusinessException(INVALID_PROFILE_IMAGE);
        }
    }

    /** JPEG 파일은 {@code FF D8 FF}로 시작한다. */
    private boolean isJpeg(byte[] imageBytes) {
        return imageBytes.length >= 3
                && (imageBytes[0] & 0xFF) == 0xFF
                && (imageBytes[1] & 0xFF) == 0xD8
                && (imageBytes[2] & 0xFF) == 0xFF;
    }

    /** PNG 파일은 8바이트 고정 시그니처 {@code 89 50 4E 47 0D 0A 1A 0A}로 시작한다. */
    private boolean isPng(byte[] imageBytes) {
        byte[] pngSignature = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        if (imageBytes.length < pngSignature.length) {
            return false;
        }
        for (int index = 0; index < pngSignature.length; index++) {
            if (imageBytes[index] != pngSignature[index]) {
                return false;
            }
        }
        return true;
    }
}
