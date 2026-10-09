package com.dfkef.footballstock.global.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.repository.MemberRepository;
import jakarta.servlet.FilterChain;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

/** 유효한 JWT라도 현재 회원이 탈퇴했거나 권한이 바뀌면 인증하지 않는다. DB 접속은 사용하지 않는다. */
class JwtAuthFilterTest {

    private final JwtTokenProvider tokenProvider = mock(JwtTokenProvider.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final JwtAuthFilter filter = new JwtAuthFilter(tokenProvider, members);

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @EnumSource(Role.class)
    void authenticatesCurrentActiveMember(Role role) throws Exception {
        Member member = new Member("user@test", "hash", "회원", role, Instant.EPOCH);
        invokeFilter(member, role.name());
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertEquals(1L, authentication.getPrincipal());
        assertEquals(java.util.List.of("ROLE_" + role.name()), authentication.getAuthorities().stream()
                .map(org.springframework.security.core.GrantedAuthority::getAuthority).toList());
    }

    @Test
    void withdrawnMemberCannotUsePreviouslyIssuedToken() throws Exception {
        Member member = new Member("user@test", "hash", "회원", Role.USER, Instant.EPOCH);
        org.springframework.test.util.ReflectionTestUtils.setField(member, "id", 1L);
        member.withdraw(Instant.EPOCH, "withdrawn-test@deleted.invalid", "탈퇴_test");
        invokeFilter(member, "USER");
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void tokenCannotKeepRemovedAdminAuthority() throws Exception {
        Member member = new Member("user@test", "hash", "회원", Role.USER, Instant.EPOCH);
        invokeFilter(member, "ADMIN");
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void missingMemberCannotAuthenticate() throws Exception {
        invokeFilter(null, "USER");
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void invalidOrRefreshTokenDoesNotQueryMember() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain next = mock(FilterChain.class);
        request.addHeader("Authorization", "Bearer refresh-or-invalid");
        when(tokenProvider.validateAccessToken("refresh-or-invalid")).thenReturn(false);

        filter.doFilter(request, response, next);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(members);
        verify(next).doFilter(request, response);
    }

    @Test
    void existingAuthenticationIsPreserved() throws Exception {
        Authentication existing = new UsernamePasswordAuthenticationToken(99L, null, java.util.List.of());
        SecurityContextHolder.getContext().setAuthentication(existing);
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain next = mock(FilterChain.class);
        request.addHeader("Authorization", "Bearer token");

        filter.doFilter(request, response, next);

        assertSame(existing, SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(tokenProvider, members);
        verify(next).doFilter(request, response);
    }

    /** 필터를 실제 호출하고 인증 여부와 관계없이 다음 필터로 요청을 넘기는지 확인한다. */
    private void invokeFilter(Member member, String tokenRole) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain next = mock(FilterChain.class);
        request.addHeader("Authorization", "Bearer token");
        when(tokenProvider.validateAccessToken("token")).thenReturn(true);
        when(tokenProvider.getMemberId("token")).thenReturn(1L);
        when(tokenProvider.getRole("token")).thenReturn(tokenRole);
        when(members.findById(1L)).thenReturn(Optional.ofNullable(member));

        filter.doFilter(request, response, next);

        verify(next).doFilter(request, response);
    }
}
