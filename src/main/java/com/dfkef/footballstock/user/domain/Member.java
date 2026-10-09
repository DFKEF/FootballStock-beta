package com.dfkef.footballstock.user.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원 한 명(테이블 {@code member}) — 사람 유저·봇·관리자가 모두 이 테이블을 쓰고 {@link Role}로만 구분한다(D9).
 * <p>
 * <b>왜 한 테이블인가</b> — 봇이 별도 테이블이면 주문·지갑·보유 경로를 두 벌 만들어야 한다. 같은 테이블이면 봇은
 * "자동으로 주문을 내는 회원"일 뿐이고, 체결 엔진은 상대가 사람인지 봇인지 몰라도 된다.
 * 대신 사람만 대상인 기능(Refresh Token 발급, 저자산 보너스, 리더보드 표시 등)은 역할을 따로 검사한다.
 * <p>
 * <b>만드는 곳</b> — {@code AuthService.signup}({@code USER}), {@code BotSetupService}(상장 때 {@code BOT}).
 * DB에 직접 넣는 계정은 {@code BCryptPasswordHashGenerator}로 비밀번호 해시를 만든다.
 * 돈은 이 행이 아니라 같은 회원 ID의 {@link Wallet}에, 주식은 {@code Holding}에 있다.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Member {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 로그인 ID. UNIQUE. */
    @Column(nullable = false, unique = true)
    private String email;

    /** BCrypt 비밀번호 해시. 평문 비밀번호는 저장하지 않는다. */
    @Column(nullable = false)
    private String passwordHash;

    /** 화면 표시 이름(최대 20자). UNIQUE라 가입 때 중복을 먼저 검사한다. */
    @Column(nullable = false, unique = true, length = 20)
    private String nickname;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    /** 저장소 안의 프로필 파일 주소. 응답에는 회원 ID 기반 조회 URL로 변환한다. 올리기 전이면 {@code null}. */
    @Column(name = "profile_img_url")
    private String profileImgURL;

    /**
     * 가입 시각.
     * <p>
     * §6.4 시간 규칙 — 서비스가 주입된 {@link java.time.Clock}으로 세팅한다.
     * {@code @CreationTimestamp}나 {@code Instant.now()} 직접 호출은 금지 (테스트에서
     * 시계를 고정할 수 없게 되므로).
     */
    @Column(nullable = false)
    private Instant createdAt;

    /** 탈퇴 시각. 주문·거래 기록 참조를 보존하기 위해 회원 행은 삭제하지 않는다. 탈퇴 전이면 {@code null}. */
    private Instant withdrawnAt;

    /**
     * 새 회원을 만든다. 저장 전이라 ID는 아직 없다.
     * <p>
     * <b>호출하는 곳</b> — {@code AuthService.signup}({@code USER}), {@code BotSetupService}({@code BOT}).
     *
     * @param passwordHash 해시한 비밀번호
     * @param createdAt 주입된 {@link java.time.Clock}으로 얻은 가입 시각
     */
    public Member(String email, String passwordHash, String nickname, Role role, Instant createdAt) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.nickname = nickname;
        this.role = role;
        this.createdAt = createdAt;
    }

    /**
     * 저장을 끝낸 프로필 파일 주소를 교체한다.
     * <p>
     * <b>호출하는 곳</b> — {@code ProfileImageService.upload}(새 주소), {@code ProfileImageService.delete}({@code null}).
     *
     * @param profileImgURL 서버가 저장을 끝낸 프로필 파일의 저장소 상대 주소
     */
    public void changeProfileImgURL(String profileImgURL) {
        this.profileImgURL = profileImgURL;
    }

    /**
     * 검증과 인코딩을 끝낸 새 비밀번호 해시로 교체한다.
     * <p>
     * <b>호출하는 곳</b> — {@code AuthService.changePassword}(현재 비밀번호를 확인한 뒤).
     *
     * @param passwordHash {@code PasswordEncoder}로 만든 새 비밀번호 해시
     */
    public void changePasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    /**
     * 중복 검사를 마친 표시 이름으로 교체한다.
     * <p><b>호출하는 곳</b> — {@code AuthService.updateMyInfo}.
     *
     * @param nickname 최대 20자의 표시 이름
     */
    public void changeNickname(String nickname) {
        this.nickname = nickname;
    }

    /**
     * 주문·보유·거래 기록 참조는 남기고 로그인 정보와 개인정보를 제거한다.
     * <p>{@code AuthService.withdraw}가 잔고 정리를 마친 뒤 호출한다.
     * <p>서비스가 중복 검사를 마친 익명 이메일·닉네임으로 바꾸고, 비밀번호 해시는 어떤 입력과도 맞지 않는 값으로 둔다.
     * 이미 탈퇴했으면 아무것도 하지 않는다.
     *
     * @param withdrawnAt 주입된 Clock으로 얻은 탈퇴 시각
     * @param anonymousEmail 개인정보가 없는 중복 검사 완료 이메일
     * @param anonymousNickname 개인정보가 없는 중복 검사 완료 표시 이름(최대 20자)
     */
    public void withdraw(Instant withdrawnAt, String anonymousEmail, String anonymousNickname) {
        if (this.withdrawnAt != null) {
            return;
        }

        this.withdrawnAt = withdrawnAt;
        this.email = anonymousEmail;
        this.nickname = anonymousNickname;
        this.passwordHash = "!";
        this.profileImgURL = null;
    }
}
