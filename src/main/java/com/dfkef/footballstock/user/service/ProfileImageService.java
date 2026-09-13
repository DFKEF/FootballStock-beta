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

/** 프로필 이미지 검증과 회원 이미지 주소 변경을 담당한다. */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProfileImageService {

    private static final long MAX_PROFILE_IMAGE_BYTES = 5L * 1024 * 1024;

    private final MemberRepository memberRepository;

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

    private void validateImageFormat(byte[] imageBytes) {
        if (!isJpeg(imageBytes) && !isPng(imageBytes)) {
            throw new BusinessException(INVALID_PROFILE_IMAGE);
        }
    }

    private boolean isJpeg(byte[] imageBytes) {
        return imageBytes.length >= 3
                && (imageBytes[0] & 0xFF) == 0xFF
                && (imageBytes[1] & 0xFF) == 0xD8
                && (imageBytes[2] & 0xFF) == 0xFF;
    }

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
