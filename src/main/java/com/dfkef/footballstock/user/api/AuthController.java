package com.dfkef.footballstock.user.api;

import com.dfkef.footballstock.user.dto.AuthResponse;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.user.dto.LoginRequest;
import com.dfkef.footballstock.user.dto.PasswordChangeRequest;
import com.dfkef.footballstock.user.dto.ProfileImageResponse;
import com.dfkef.footballstock.user.dto.RefreshTokenRequest;
import com.dfkef.footballstock.user.dto.SignupRequest;
import com.dfkef.footballstock.user.dto.TokenResponse;
import com.dfkef.footballstock.user.service.AuthService;
import com.dfkef.footballstock.user.service.ProfileImageService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.validation.annotation.Validated;

/**
 * 회원가입·로그인·토큰 재발급과 내 계정(정보·비밀번호·프로필 이미지) API({@code /api/auth}, §9.1).
 * <p>
 * 가입·로그인·재발급·닉네임 중복 확인은 로그인 없이 부를 수 있고, 나머지는 Access Token이 필요하다({@code SecurityConfig}).
 * Controller는 입력 검증({@code @Valid})과 위임만 하고 규칙은 {@code AuthService}·{@code ProfileImageService}에 있다.
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Validated
@Tag(name = "인증", description = "회원가입·로그인·JWT 재발급과 내 계정 관리")
public class AuthController {

    private final AuthService authService;
    private final ProfileImageService profileImageService;

    /**
     * 일반 회원 계정과 지갑·기본 관심 폴더를 생성하고 시드머니를 지급한다.
     *
     * @param request 이메일·비밀번호·닉네임
     */
    @PostMapping("/signup")
    @Operation(summary = "회원가입", description = "일반 회원과 지갑·기본 관심 폴더를 만들고 시드머니를 지급합니다.")
    @ResponseStatus(HttpStatus.CREATED)
    public void signup(@Valid @RequestBody SignupRequest request) {
        authService.signup(request);
    }

    /**
     * 이메일과 비밀번호를 확인하고 JWT를 발급한다.
     *
     * @param request 이메일·비밀번호
     * @return Access Token과 일반 회원에게만 제공되는 Refresh Token
     */
    @PostMapping("/login")
    @Operation(summary = "로그인", description = "일반 회원은 Access·Refresh JWT를, 관리자는 Access JWT만 발급받습니다.")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    /**
     * 일반 회원의 Refresh Token을 검증하고 새 Access Token을 발급한다.
     * 이 경로에는 Access Token 인증이 필요하지 않다.
     *
     * @param request 로그인 때 발급받은 Refresh Token
     * @return 새 Access Token과 기존 Refresh Token
     */
    @PostMapping("/refresh")
    @Operation(summary = "Access Token 재발급", description = "일반 회원의 유효한 Refresh Token으로 새 Access Token을 발급합니다.")
    public TokenResponse refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return authService.refresh(request);
    }

    /** 입력한 닉네임의 현재 사용 가능 여부를 조회한다. */
    @GetMapping("/nickname-available")
    @Operation(summary = "닉네임 중복 확인", description = "회원 닉네임이 아직 등록되지 않았는지 반환합니다.")
    public AuthResponse.NicknameAvailability isNicknameAvailable(
            @RequestParam @NotBlank @Size(max = 20) String nickname
    ) {
        return authService.isNicknameAvailable(nickname);
    }

    /**
     * 인증된 회원의 기본 계정 정보를 조회한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @return 이메일·닉네임·역할·프로필 이미지·가입 시각
     */
    @GetMapping("/my")
    @Operation(summary = "내 정보 조회", security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH))
    public AuthResponse.MyInfo getMyInfo(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId
    ) {
        return authService.getMyInfo(memberId);
    }

    /**
     * 현재 비밀번호를 확인하고 새 비밀번호로 변경한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param request 현재 비밀번호와 새 비밀번호
     */
    @PatchMapping("/password")
    @Operation(summary = "비밀번호 변경", description = "현재 비밀번호를 확인한 뒤 새 비밀번호 해시로 변경합니다.", security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH))
    public void changePassword(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @Valid @RequestBody PasswordChangeRequest request
    ) {
        authService.changePassword(memberId, request);
    }

    /**
     * 내 프로필 이미지를 업로드하거나 교체한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param file 최대 5MB의 JPEG 또는 PNG 파일
     * @return 현재 설정된 프로필 이미지 주소
     */
    @PostMapping(value = "/my/profile-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "프로필 이미지 업로드", description = "최대 5MB의 JPEG 또는 PNG 프로필 이미지를 업로드합니다.", security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH))
    public ProfileImageResponse uploadProfileImage(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @RequestPart("file") MultipartFile file
    ) {
        return profileImageService.upload(memberId, file);
    }
}
