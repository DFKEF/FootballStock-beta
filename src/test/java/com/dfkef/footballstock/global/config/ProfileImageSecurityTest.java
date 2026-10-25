package com.dfkef.footballstock.global.config;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dfkef.footballstock.global.auth.JwtAuthFilter;
import com.dfkef.footballstock.global.auth.JwtTokenProvider;
import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.api.FixtureController;
import java.util.List;
import com.dfkef.footballstock.user.api.AuthController;
import com.dfkef.footballstock.user.service.AuthService;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.service.ProfileImageService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** 실제 Security 필터로 사진·경기 배당의 허용된 조회만 공개되는지 확인한다. DB나 서버 프로세스는 쓰지 않는다. */
class ProfileImageSecurityTest {

    @Test
    void onlyGetAndHeadArePublic() throws Exception {
        try (AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.register(TestConfig.class);
            context.refresh();
            when(context.getBean(ProfileImageService.class).getImage(1L))
                    .thenReturn(new byte[]{(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a});
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                    .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
            mvc.perform(get("/api/auth/profile-image/1")).andExpect(status().isOk());
            mvc.perform(head("/api/auth/profile-image/1")).andExpect(status().isOk());
            mvc.perform(post("/api/auth/profile-image/1")).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/profile-images/photo.png")).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/auth/my/profile-image")).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void fixtureDividendGetIsPublicButChangesRemainProtected() throws Exception {
        try (AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.register(TestConfig.class);
            context.refresh();
            when(context.getBean(DividendService.class).getFixtureDividends(10L)).thenReturn(List.of());
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                    .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
            mvc.perform(get("/api/fixtures/10/dividend")).andExpect(status().isOk());
            mvc.perform(post("/api/fixtures/10/dividend")).andExpect(status().isUnauthorized());
            mvc.perform(head("/api/fixtures/10/dividend")).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/admin/fixtures/10/dividend-preview")).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/admin/fixtures/10/settlement-hold")).andExpect(status().isUnauthorized());
        }
    }

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, AuthController.class, FixtureController.class})
    static class TestConfig {
        @Bean
        AuthService authService() {
            return mock(AuthService.class);
        }

        @Bean
        ProfileImageService profileImageService() {
            return mock(ProfileImageService.class);
        }

        @Bean
        DividendService dividendService() {
            return mock(DividendService.class);
        }

        @Bean
        JwtAuthFilter jwtAuthFilter() {
            return new JwtAuthFilter(mock(JwtTokenProvider.class), mock(MemberRepository.class));
        }
    }
}
