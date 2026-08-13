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

/** 회원 — 유저와 봇이 같은 테이블을 쓴다 ({@link Role}, D9). */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Member {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String passwordHash;

    @Column(nullable = false, unique = true, length = 20)
    private String nickname;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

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

    public Member(String email, String passwordHash, String nickname, Role role, Instant createdAt) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.nickname = nickname;
        this.role = role;
        this.createdAt = createdAt;
    }
}
