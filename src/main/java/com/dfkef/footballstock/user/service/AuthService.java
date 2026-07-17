package com.dfkef.footballstock.user.service;

import com.dfkef.footballstock.user.dto.LoginRequest;
import com.dfkef.footballstock.user.dto.SignupRequest;
import com.dfkef.footballstock.user.dto.TokenResponse;
import com.dfkef.footballstock.user.repository.MemberRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final MemberRepository memberRepository;
    private final Clock clock;
    // TODO Week 1: WalletRepository, PasswordEncoder, JwtTokenProvider, LedgerService 주입

    public void signup(SignupRequest request) {
        // TODO Week 1 (@Transactional):
        //   1. 이메일 중복 검사 → DUPLICATE_EMAIL
        //   2. Member 저장 (role=USER, passwordHash, createdAt은 clock으로)
        //   3. Wallet 생성 (balance 0)
        //   4. 시드머니 100,000pt 지급 — 직접 balance 세팅 금지!
        //      LedgerService.record(reason=SEED, BONUS_POOL → USER)를 통해서만 (§4.3)
        throw new UnsupportedOperationException("TODO Week 1");
    }

    public TokenResponse login(LoginRequest request) {
        // TODO Week 1: 조회 → 비밀번호 검증 → LOGIN_FAILED / JWT 발급
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
