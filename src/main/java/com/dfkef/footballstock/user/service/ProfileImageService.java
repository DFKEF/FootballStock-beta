package com.dfkef.footballstock.user.service;

import static com.dfkef.footballstock.global.error.ErrorCode.INVALID_PROFILE_IMAGE;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.dto.ProfileImageResponse;
import com.dfkef.footballstock.user.repository.MemberRepository;
import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.util.Iterator;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import com.dfkef.footballstock.global.storage.FileStorage;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

/**
 * 프로필 이미지 파일을 검증하고 회원의 이미지 주소를 바꾼다.
 * <p>
 * <b>호출하는 곳</b> — {@code AuthController.uploadProfileImage}.
 * Config가 선택한 저장소에 파일을 저장한다. 기존 파일은 DB 커밋 뒤 삭제한다.
 * <p><b>저장과 응답 주소</b>
 * <ul>
 *   <li>DB({@code Member.profileImgURL})에는 저장소 안 상대 경로({@code profiles/회원ID_UUID.확장자})만 남긴다.</li>
 *   <li>응답에는 회원 ID로 고정된 공개 주소({@code /api/auth/profile-image/회원ID})를 준다. 파일명은 밖으로 드러내지 않는다.</li>
 * </ul>
 * <p><b>파일과 DB를 맞추는 방법</b>: 파일 저장소는 트랜잭션에 묶이지 않는다. 그래서 커밋되면 옛 파일을, 롤백되면 새 파일을
 * 트랜잭션 완료 콜백에서 지운다({@link #registerCleanup}).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProfileImageService {

    private static final long MAX_PROFILE_IMAGE_BYTES = 5L * 1024 * 1024;
    private static final long MAX_IMAGE_PIXELS = 32_000_000L;
    private static final int MAX_IMAGE_EDGE = 256;
    private static final int MAX_STORED_IMAGE_BYTES = 512 * 1024;
    private static final String IMAGE_PATH = "/api/auth/profile-image/";
    private static final String STORAGE_PATH = "profiles/";
    private static final Pattern FILE_NAME = Pattern.compile(
            "[1-9][0-9]*_[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png)");

    private final MemberRepository memberRepository;
    private final FileStorage fileStorage;

    /** Host 헤더 대신 설정된 서버 주소로 공개 이미지 URL을 만든다. */
    @Value("${file.profile-image.public-base-url:http://localhost:8080}")
    private String profileImageURL;

    /**
     * JPEG 또는 PNG 파일을 검증하고 회원의 프로필 이미지 주소를 바꾼다.
     * <p>
     * 최대 256×256으로 줄여 다시 인코딩한다. 파일명은 인증된 회원 ID와 새 UUID로 만든다.
     * <p><b>흐름</b>
     * <ol>
     *   <li>크기·형식을 확인하고 실제로 디코딩해 작은 이미지로 다시 인코딩한다.</li>
     *   <li>회원 락을 잡고 저장 이름과 공개 주소를 만든다.</li>
     *   <li>새 파일을 저장하고, 커밋·롤백 뒤 정리할 파일을 등록한 다음 주소를 바꾼다.</li>
     * </ol>
     * <p><b>호출하는 곳</b>: {@code AuthController.uploadProfileImage}({@code POST /api/auth/my/profile-image}).
     *
     * @param memberId 프로필 이미지를 바꿀 회원 ID
     * @param file 최대 5MB의 JPEG 또는 PNG 파일
     * @return 이번에 저장한 파일의 공개 조회 주소
     */
    @Transactional
    public ProfileImageResponse upload(long memberId, MultipartFile file) {
        /*
            1단계: 업로드 경계에서 크기·형식을 확인하고 실제 디코딩 후 작은 이미지로 다시 인코딩한다
         */
        byte[] imageBytes = readImageBytes(file);
        validateImageFormat(imageBytes);

        String format = isPng(imageBytes) ? "png" : "jpg";
        byte[] storedImageBytes = prepareImage(imageBytes, format);

        /*
            2단계: 같은 회원의 교체·삭제·탈퇴를 락으로 직렬화하고 서버가 저장 이름을 생성한다.
                  옛 파일 이름은 커밋 뒤 지우려고 먼저 기억해 둔다
         */
        Member member = findActiveMemberWithLock(memberId);
        String previousFileName = storedFileName(member.getProfileImgURL(), memberId);
        String fileName = memberId + "_" + UUID.randomUUID() + "." + format;
        String storedPath = STORAGE_PATH + fileName;
        String imageUrl = publicBaseUrl() + IMAGE_PATH + memberId;
        if (memberId <= 0 || storedPath.length() > 255) {
            throw new IllegalStateException("Invalid profile image URL configuration");
        }

        /*
            3단계: 새 파일 저장이 성공한 뒤 주소를 바꾼다. 롤백이면 새 파일, 커밋이면 옛 파일을 정리한다
         */
        requireTransaction();
        fileStorage.save(storedPath, storedImageBytes, format.equals("png") ? "image/png" : "image/jpeg");
        registerCleanup(previousFileName, storedPath);
        member.changeProfileImgURL(storedPath);

        log.info("Profile image updated. memberId={}, imageBytes={}", memberId, storedImageBytes.length);
        return new ProfileImageResponse(imageUrl);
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

    /**
     * 회원의 프로필 이미지 주소를 지운다. 이미 비어 있으면 그대로 둔다.
     * <p>DB 변경이 커밋된 뒤 이전 파일을 삭제한다. 삭제 실패는 로그에 남기고 커밋 결과를 유지한다.
     * <p><b>호출하는 곳</b>: {@code AuthController.deleteProfileImage}({@code DELETE /api/auth/my/profile-image}),
     * {@code AuthService.withdraw}(탈퇴할 때 같은 트랜잭션에서).
     *
     * @param memberId 인증된 회원 ID
     */
    @Transactional
    public void delete(long memberId) {
        // 회원을 확인하고 화면에서 쓰는 이미지 주소를 제거한다.
        Member member = findActiveMemberWithLock(memberId);
        String previousFileName = storedFileName(member.getProfileImgURL(), memberId);

        // 파일은 커밋된 뒤에 지운다. 새로 만든 파일이 없으니 롤백 때 지울 것은 없다.
        requireTransaction();
        registerCleanup(previousFileName, null);
        member.changeProfileImgURL(null);

        log.info("Profile image removed. memberId={}, hadStoredFile={}", memberId, previousFileName != null);
    }

    /**
     * 회원의 현재 DB 주소로 사진을 읽는다. 회원·사진 없음은 404, 저장소 장애는 서버 오류로 전달한다.
     * <p>탈퇴한 회원이거나 DB 주소가 이 회원의 파일이 아니면 사진이 없는 것으로 본다.
     * <p><b>호출하는 곳</b>: {@code AuthController.getProfileImage}({@code GET /api/auth/profile-image/{memberId}}, 로그인 없이).
     */
    @Transactional(readOnly = true)
    public byte[] getImage(long memberId) throws FileNotFoundException {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new FileNotFoundException("Profile image not found"));
        String fileName = storedFileName(member.getProfileImgURL(), memberId);
        if (member.getWithdrawnAt() != null || fileName == null) {
            throw new FileNotFoundException("Profile image not found");
        }
        return fileStorage.read(fileName);
    }

    /** 업로드·내 정보 응답에서 내부 파일 주소 대신 회원 ID 기반 공개 조회 주소를 사용한다. 사진이 없으면 {@code null}. 호출: {@code AuthService.getMyInfo}. */
    public String getImageUrl(long memberId, String storedPath) {
        return storedFileName(storedPath, memberId) == null ? null : publicBaseUrl() + IMAGE_PATH + memberId;
    }

    /**
     * 디코딩 전에 픽셀 수를 검사해 압축 크기만 작은 대형 이미지의 메모리 사용을 제한한다.
     * <p>긴 변이 256px를 넘으면 비율을 지켜 줄이고, 다시 인코딩한 결과가 512KB를 넘으면 거절한다. 호출: {@link #upload}.
     */
    private byte[] prepareImage(byte[] imageBytes, String format) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(imageBytes))) {
            /*
                1단계: 이미지를 읽을 수 있는 리더를 찾고, 헤더로 판별한 형식과 실제 형식이 같은지 본다
             */
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new BusinessException(INVALID_PROFILE_IMAGE);
            }

            ImageReader reader = readers.next();
            try {
                String decodedFormat = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!(format.equals(decodedFormat) || (format.equals("jpg") && decodedFormat.equals("jpeg")))) {
                    throw new BusinessException(INVALID_PROFILE_IMAGE);
                }

                /*
                    2단계: 픽셀을 풀기 전에 가로·세로만 읽어 너무 큰 이미지를 거절한다
                 */
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_IMAGE_PIXELS) {
                    throw new BusinessException(INVALID_PROFILE_IMAGE);
                }

                /*
                    3단계: 긴 변을 256px 이하로 맞춰 새 이미지에 다시 그린다
                 */
                BufferedImage source = reader.read(0);
                double scale = Math.min(1.0, (double) MAX_IMAGE_EDGE / Math.max(width, height));
                int targetWidth = Math.max(1, (int) (width * scale));
                int targetHeight = Math.max(1, (int) (height * scale));

                BufferedImage resized = new BufferedImage(targetWidth, targetHeight,
                        format.equals("png") ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = resized.createGraphics();
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    graphics.drawImage(source, 0, 0, targetWidth, targetHeight, null);
                } finally {
                    graphics.dispose();
                }

                /*
                    4단계: 원래 형식으로 다시 인코딩하고, 결과가 너무 크면 거절한다
                 */
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                if (!ImageIO.write(resized, format, output) || output.size() > MAX_STORED_IMAGE_BYTES) {
                    throw new BusinessException(INVALID_PROFILE_IMAGE);
                }
                return output.toByteArray();
            } finally {
                reader.dispose();
            }
        } catch (IOException exception) {
            throw new BusinessException(INVALID_PROFILE_IMAGE);
        }
    }

    /** 설정된 HTTP(S) 주소만 사용한다. 요청의 Host 헤더로 공개 URL을 만들지 않는다. 끝의 {@code /}는 떼고 쓴다. */
    private String publicBaseUrl() {
        String baseUrl = profileImageURL.replaceAll("/+$", "");
        URI uri = URI.create(baseUrl);
        if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                || uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IllegalStateException("Invalid profile image public base URL");
        }
        return baseUrl;
    }

    /**
     * DB 주소가 해당 회원의 파일인 경우에만 읽기·삭제에 사용한다. 임의 외부 URL은 조회하지 않는다.
     * <p>지금 형식({@code profiles/파일명})과 예전 형식(공개 주소 + {@code /api/profile-images/파일명}) 둘 다 받는다.
     *
     * @return 저장소 안 상대 경로. 이 회원의 파일이 아니면 {@code null}
     */
    private String storedFileName(String imageUrl, long memberId) {
        if (imageUrl == null) {
            return null;
        }
        String prefix = STORAGE_PATH;
        if (!imageUrl.startsWith(prefix)) {
            // 이전 구현에서 저장한 주소도 HTTP로 다시 요청하지 않고 파일 참조로만 읽는다.
            prefix = publicBaseUrl() + "/api/profile-images/";
            if (!imageUrl.startsWith(prefix)) {
                return null;
            }
        }
        String fileName = imageUrl.substring(prefix.length());
        return validFileName(fileName) && fileName.startsWith(memberId + "_") ? STORAGE_PATH + fileName : null;
    }

    /** 파일명이 {@code 양수회원ID_UUID.jpg|png} 모양인지 본다. 호출: {@link #storedFileName}. */
    private boolean validFileName(String fileName) {
        if (fileName == null || !FILE_NAME.matcher(fileName).matches()) {
            return false;
        }
        try {
            return Long.parseLong(fileName.substring(0, fileName.indexOf('_'))) > 0;
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    /** 파일 작업을 DB 커밋 결과에 연결할 수 없는 호출은 저장 전에 중단한다. */
    private void requireTransaction() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Profile image changes require a transaction");
        }
    }

    /**
     * 트랜잭션 결과에 맞춰 지울 파일을 등록한다.
     * <p>커밋되면 옛 파일을, 롤백되면 이번에 새로 저장한 파일을 지운다. 지울 것이 없으면 {@code null}을 넘긴다.
     * 호출: {@link #upload}, {@link #delete}.
     */
    private void registerCleanup(String previousFileName, String newFileName) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteQuietly(previousFileName);
            }

            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    deleteQuietly(newFileName);
                }
            }
        });
    }

    /** 커밋 뒤 파일 정리 실패로 이미 성공한 회원 변경을 실패로 응답하지 않는다. */
    private void deleteQuietly(String fileName) {
        if (fileName == null) {
            return;
        }
        try {
            fileStorage.delete(fileName);
        } catch (RuntimeException exception) {
            log.error("Failed to clean profile image. fileName={}", fileName, exception);
        }
    }

    /** 사진 변경과 탈퇴를 같은 회원 락으로 직렬화한다. 탈퇴한 회원의 개인정보는 다시 저장하지 않는다. */
    private Member findActiveMemberWithLock(long memberId) {
        Member member = memberRepository.findWithLockById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (member.getWithdrawnAt() != null) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }
        return member;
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
