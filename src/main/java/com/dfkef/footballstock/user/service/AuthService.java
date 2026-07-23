package com.dfkef.footballstock.user.service;

import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.dto.LoginRequest;
import com.dfkef.footballstock.user.dto.SignupRequest;
import com.dfkef.footballstock.user.dto.TokenResponse;
import com.dfkef.footballstock.user.repository.MemberRepository;
import java.time.Clock;

import jakarta.validation.constraints.Email;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 회원가입·로그인을 담당한다. */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final MemberRepository memberRepository;
    private final Clock clock;
    // TODO Week 1: WalletRepository, PasswordEncoder, JwtTokenProvider, AccountTransactionService 주입

    /**
     * 회원가입.
     * <p>
     * TODO Week 1 ({@code @Transactional}):
     * <ol>
     *   <li>이메일 중복 검사 → {@code DUPLICATE_EMAIL}
     *   <li>{@code Member} 저장 ({@code role=USER}, {@code passwordHash},
     *       {@code createdAt}은 주입된 {@link Clock}으로)
     *   <li>{@code Wallet} 생성 ({@code balance} 0)
     *   <li>시드머니 100,000pt 지급 — {@code balance}를 직접 세팅하는 것은 금지.
     *       반드시 {@code AccountTransactionService.record(reason=SEED, BONUS_POOL → USER)}를 거친다 (§4.3)
     * </ol>
     *
     * @param request 이메일·비밀번호·닉네임
     */
    public void signup(SignupRequest request) {
        throw new UnsupportedOperationException("TODO Week 1");
    }

    /**
     * 로그인.
     * <p>
     * TODO Week 1: 회원 조회 → 비밀번호 검증(불일치 시 {@code LOGIN_FAILED}) → JWT 발급.
     *
     * @param request 이메일·비밀번호
     * @return 발급된 access token
     */
    public TokenResponse login(LoginRequest request) {
        throw new UnsupportedOperationException("TODO Week 1");
    }

    public void testSignUp(SignupRequest request) {
        Member member = new Member(request.email(), request.password(), request.nickname(),
                Role.USER, clock.instant());
        memberRepository.save(member);
    }

    public Member findByEmail(@Email String email) {
        return memberRepository.findByEmail(email).get();
    }
}
