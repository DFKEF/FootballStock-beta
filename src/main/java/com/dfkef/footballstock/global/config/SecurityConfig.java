package com.dfkef.footballstock.global.config;

import com.dfkef.footballstock.global.auth.JwtAuthFilter;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Spring Security 설정 — 어떤 URL을 누가 부를 수 있는지와 비밀번호 해시 방식을 정한다.
 * <p>
 * <b>정책 요약</b>
 * <ul>
 *   <li>로그인 없이 열림: Swagger, 가입·로그인·토큰 재발급, {@code /api/players/**}(선수·차트·호가·체결 조회), 수수료율 조회, 프로필 사진 GET·HEAD
 *   <li>{@code /api/admin/**}: {@code ADMIN} 역할만
 *   <li>{@code POST /api/notifications}(관리자 공지 발송): {@code ADMIN} 역할만. 같은 경로의 조회·읽음·삭제는 로그인만 필요
 *   <li>그 밖의 모든 요청: 로그인 필요(없으면 401)
 * </ul>
 * 세션을 만들지 않고, 요청마다 {@link JwtAuthFilter}가 토큰으로 회원을 확인한다.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * HTTP 보안 필터 체인을 만든다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>CSRF 보호를 끈다 — 쿠키 세션이 없고 토큰을 헤더로 보내므로 필요 없다.
     *   <li>세션을 만들지 않는다.
     *   <li>인증이 필요한데 없으면 로그인 화면으로 보내지 않고 401만 돌려준다.
     *   <li>URL별 권한 규칙을 건다(클래스 설명의 정책 요약).
     *   <li>{@link JwtAuthFilter}를 기본 로그인 필터 앞에 둔다 — 권한 검사 전에 토큰의 회원이 채워져 있어야 하기 때문이다.
     * </ol>
     *
     * @param http Spring Security가 주입하는 설정 빌더
     * @param jwtAuthFilter Bearer 토큰을 SecurityContext로 바꾸는 필터
     * @return 구성된 필터 체인
     * @throws Exception 설정 중 오류 발생 시
     */
    @Bean
    public SecurityFilterChain filterChain(
            HttpSecurity http,
            JwtAuthFilter jwtAuthFilter
    ) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint((request, response, authException) ->
                                response.sendError(HttpServletResponse.SC_UNAUTHORIZED)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/api/auth/profile-image/*").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/api/auth/profile-image/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/fixtures/*/dividend").permitAll()
                        .requestMatchers(
                                "/swagger-ui/**",
                                "/v3/api-docs/**",
                                "/swagger-ui.html",

                                "/api/auth/signup",
                                "/api/auth/login",
                                "/api/auth/refresh",
                                "/api/auth/nickname-available",

                                "/api/players/**",
                                "/api/market/commission"
                        ).permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/notifications").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /**
     * 비밀번호 해시 인코더(BCrypt). 평문 비밀번호는 어디에도 저장하지 않는다.
     * <p>
     * <b>쓰는 곳</b> — {@code AuthService}: 가입·비밀번호 변경 때 해시를 만들고({@code encode}), 로그인·현재 비밀번호 확인 때 비교한다({@code matches}).
     *
     * @return BCrypt 기반 {@link PasswordEncoder}
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
