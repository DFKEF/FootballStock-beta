package com.dfkef.footballstock.user.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.user.service.ProfileImageService;
import com.dfkef.footballstock.user.service.AuthService;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.global.storage.FileStorage;
import com.dfkef.footballstock.global.storage.LocalFileStorage;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;
import java.io.FileNotFoundException;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 공개 사진 응답의 형식·캐시·404 계약을 확인한다. 실제 서버나 Security 필터 실행은 아니다. */
class AuthControllerProfileImageTest {

    @TempDir
    Path directory;

    @Test
    void sameMemberEndpointReadsCurrentDbReference() throws Exception {
        Member member = new Member("member@test", "hash", "회원", Role.USER, Instant.EPOCH);
        MemberRepository repository = mock(MemberRepository.class);
        when(repository.findById(1L)).thenReturn(Optional.of(member));
        FileStorage storage = new LocalFileStorage(directory);
        byte[] first = png(0xffff0000);
        byte[] second = png(0xff0000ff);
        String firstPath = "profiles/1_550e8400-e29b-41d4-a716-446655440000.png";
        String secondPath = "profiles/1_550e8400-e29b-41d4-a716-446655440001.png";
        storage.save(firstPath, first, "image/png");
        storage.save(secondPath, second, "image/png");
        ProfileImageService realService = new ProfileImageService(repository, storage);
        ReflectionTestUtils.setField(realService, "profileImageURL", "http://localhost:8080");
        MockMvc connected = MockMvcBuilders.standaloneSetup(new AuthController(mock(AuthService.class), realService)).build();

        member.changeProfileImgURL(firstPath);
        connected.perform(get("/api/auth/profile-image/1")).andExpect(content().bytes(first));
        member.changeProfileImgURL(secondPath);
        connected.perform(get("/api/auth/profile-image/1")).andExpect(content().bytes(second));
        member.changeProfileImgURL(null);
        connected.perform(get("/api/auth/profile-image/1")).andExpect(status().isNotFound());
        connected.perform(get("/api/auth/profile-image/2")).andExpect(status().isNotFound());
    }

    private final ProfileImageService service = mock(ProfileImageService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AuthController(mock(AuthService.class), service)).build();

    private byte[] png(int color) throws Exception {
        BufferedImage image = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, color);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    @Test
    void servesImageAndHeadWithCacheAndNoSniff() throws Exception {
        byte[] png = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
        when(service.getImage(1L)).thenReturn(png);
        mvc.perform(get("/api/auth/profile-image/1"))
                .andExpect(status().isOk()).andExpect(content().contentType("image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "max-age=60, public"))
                .andExpect(content().bytes(png));
        mvc.perform(head("/api/auth/profile-image/1"))
                .andExpect(status().isOk()).andExpect(content().string(""));
    }

    @Test
    void missingImageReturnsUncached404() throws Exception {
        when(service.getImage(2L)).thenThrow(new FileNotFoundException());
        mvc.perform(get("/api/auth/profile-image/2"))
                .andExpect(status().isNotFound()).andExpect(header().string("Cache-Control", "no-store"));
    }
}
