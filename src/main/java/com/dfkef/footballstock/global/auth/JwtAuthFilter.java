package com.dfkef.footballstock.global.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.dfkef.footballstock.user.repository.MemberRepository;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 요청 헤더의 Access Token을 읽어 "이 요청은 회원 N(역할 R)이 보냈다"를 {@code SecurityContext}에 적는 필터.
 * <p>
 * <b>왜 있나</b> — 서버는 로그인 세션을 저장하지 않는다({@code STATELESS}). 그래서 요청마다 토큰에서 회원 ID·역할을
 * 꺼내야 Controller가 {@code @AuthenticationPrincipal}로 회원 ID를 받고, {@code /api/admin/**}의 ADMIN 검사가 동작한다.
 * <p>
 * <b>등록하는 곳</b> — {@link com.dfkef.footballstock.global.config.SecurityConfig#filterChain}이
 * 기본 로그인 필터({@code UsernamePasswordAuthenticationFilter}) 앞에 끼운다.
 * <p>
 * <b>흐름</b>
 * <ol>
 *   <li>{@code Authorization} 헤더가 {@code Bearer }로 시작하고 아직 인증 정보가 없을 때만 처리한다.
 *   <li>{@link JwtTokenProvider#validateAccessToken}으로 서명·만료·토큰 종류를 확인한다. Refresh Token은 여기서 걸러진다.
 *   <li>회원 ID를 인증 주체로, {@code ROLE_역할}을 권한으로 담아 기록한다.
 *   <li>토큰이 없거나 틀려도 요청을 막지 않고 다음 필터로 넘긴다 — 막을지는 {@code SecurityConfig}의 URL 규칙이 정한다.
 * </ol>
 */
@Component
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenProvider jwtTokenProvider;
    private final MemberRepository memberRepository;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");

        // 유효한 Bearer 토큰의 회원 ID와 역할을 현재 요청의 인증 주체로 등록한다.
        if (authorization != null
                && authorization.startsWith(BEARER_PREFIX)
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            String token = authorization.substring(BEARER_PREFIX.length());
            // Refresh Token은 API 인증에 사용할 수 없고 Access Token만 허용한다.
            if (jwtTokenProvider.validateAccessToken(token)) {
                long memberId = jwtTokenProvider.getMemberId(token);
                String role = jwtTokenProvider.getRole(token);
                // 서명이 유효해도 탈퇴한 회원이나 DB 역할이 달라진 계정은 인증하지 않는다. 인증 없이 다음 필터로 넘겨 401이 된다.
                boolean activeMember = memberRepository.findById(memberId)
                        .filter(member -> member.getWithdrawnAt() == null)
                        .filter(member -> member.getRole().name().equals(role))
                        .isPresent();
                if (!activeMember) {
                    filterChain.doFilter(request, response);
                    return;
                }
                // 인증 주체 = 회원 ID. hasRole("ADMIN")은 "ROLE_ADMIN" 권한을 찾으므로 역할 앞에 ROLE_를 붙인다.
                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(
                                memberId,
                                null,
                                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
                authentication.setDetails(
                        new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        }

        filterChain.doFilter(request, response);
    }
}
