package com.dfkef.footballstock.global.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

/** Spring Security 설정 — 인증 필터 체인과 비밀번호 인코더를 정의한다. */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /**
     * HTTP 보안 필터 체인.
     * <p>
     * TODO Week 1: {@code JwtAuthFilter} 등록. {@code /api/auth/**}만 permitAll,
     * 나머지는 인증 필요, {@code /api/admin/**}는 {@code ROLE_ADMIN} (관리자 부트스트랩은 §9.2).
     *
     * @param http Spring Security가 주입하는 설정 빌더
     * @return 구성된 필터 체인
     * @throws Exception 설정 중 오류 발생 시
     */
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    /**
     * 비밀번호 해시 인코더.
     *
     * @return BCrypt 기반 {@link PasswordEncoder}
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
