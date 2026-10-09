package com.dfkef.footballstock.user.service;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;

import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.repository.MemberRepository;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.mock.web.MockMultipartFile;
import com.dfkef.footballstock.global.storage.FileStorage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.nio.file.Path;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.util.List;
import com.dfkef.footballstock.global.storage.LocalFileStorage;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.support.TransactionSynchronization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 실제 이미지 파일과 주소 변경, 커밋·롤백 콜백을 확인한다. DB 롤백 자체를 검증하는 테스트는 아니다. */
class ProfileImageServiceTest {

    @TempDir
    Path directory;

    @Test
    void withdrawnMemberImageIsNotRead() {
        Member member = activeMember();
        member.changeProfileImgURL("profiles/1_550e8400-e29b-41d4-a716-446655440000.png");
        ReflectionTestUtils.setField(member, "withdrawnAt", Instant.EPOCH);
        FileStorage storage = mock(FileStorage.class);
        ProfileImageService service = service(member, storage);
        assertThrows(FileNotFoundException.class, () -> service.getImage(1L));
        verifyNoInteractions(storage);
    }

    @Test
    void publicUrlDoesNotExposeStoredFileName() {
        ProfileImageService service = service(activeMember(), mock(FileStorage.class));
        assertEquals("http://localhost:8080/api/auth/profile-image/1",
                service.getImageUrl(1L, "profiles/1_550e8400-e29b-41d4-a716-446655440000.png"));
        assertNull(service.getImageUrl(1L, null));
    }

    @Test
    void rejectsPixelBombBeforeDecoding() throws Exception {
        byte[] bytes = png(10, 10).getBytes();
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        buffer.putInt(16, 100_000);
        buffer.putInt(20, 100_000);
        CRC32 checksum = new CRC32();
        checksum.update(bytes, 12, 17);
        buffer.putInt(29, (int) checksum.getValue());
        FileStorage storage = mock(FileStorage.class);
        ProfileImageService service = service(activeMember(), storage);
        assertThrows(BusinessException.class, () -> service.upload(1L, new MockMultipartFile("file", bytes)));
        verifyNoInteractions(storage);
    }

    @Test
    void jpegIsDecodedAndStoredAsJpeg() throws Exception {
        Member member = activeMember();
        ProfileImageService service = localService(member);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(400, 800, BufferedImage.TYPE_INT_RGB), "jpg", output);
        service.upload(1L, new MockMultipartFile("file", output.toByteArray()));
        String name = member.getProfileImgURL();
        assertTrue(name.endsWith(".jpg"));
        BufferedImage stored = ImageIO.read(new ByteArrayInputStream(service.getImage(1L)));
        assertEquals(128, stored.getWidth());
        assertEquals(256, stored.getHeight());
    }

    @Test
    void savesReadsResizesAndPreservesPngAlpha() throws Exception {
        Member member = activeMember();
        ProfileImageService service = localService(member);
        String url = service.upload(1L, png(800, 400)).profileImageUrl();
        String fileName = member.getProfileImgURL();
        assertEquals("http://localhost:8080/api/auth/profile-image/1", url);
        assertTrue(fileName.matches("profiles/1_[0-9a-f-]{36}\\.png"));
        BufferedImage saved = ImageIO.read(new ByteArrayInputStream(service.getImage(1L)));

        assertEquals(256, saved.getWidth());
        assertEquals(128, saved.getHeight());
        assertEquals(0, saved.getRGB(0, 0) >>> 24);
        assertTrue(service.getImage(1L).length <= 512 * 1024);
        String second = service.upload(1L, png(10, 10)).profileImageUrl();
        assertEquals(url, second);
        assertNotEquals(fileName, member.getProfileImgURL());
    }

    @Test
    void replacementDeletesOldFileOnlyAfterCommit() throws Exception {
        Member member = activeMember();
        ProfileImageService service = localService(member);
        service.upload(1L, png(10, 10));
        String first = member.getProfileImgURL();
        completeTransaction(true);
        TransactionSynchronizationManager.initSynchronization();

        service.upload(1L, png(10, 10));
        String second = member.getProfileImgURL();
        assertNotNull(readFile(first));
        completeTransaction(true);
        TransactionSynchronizationManager.initSynchronization();

        assertThrows(FileNotFoundException.class, () -> readFile(first));
        assertNotNull(readFile(second));
    }

    @Test
    void rollbackDeletesNewFileAndKeepsPreviousFile() throws Exception {
        Member member = activeMember();
        ProfileImageService service = localService(member);
        service.upload(1L, png(10, 10));
        String first = member.getProfileImgURL();
        completeTransaction(true);
        TransactionSynchronizationManager.initSynchronization();
        service.upload(1L, png(10, 10));
        String second = member.getProfileImgURL();

        completeTransaction(false);
        TransactionSynchronizationManager.initSynchronization();
        assertNotNull(readFile(first));
        assertThrows(FileNotFoundException.class, () -> readFile(second));
    }

    @Test
    void deletionClearsAddressButKeepsFileUntilCommit() throws Exception {
        Member member = activeMember();
        ProfileImageService service = localService(member);
        service.upload(1L, png(10, 10));
        String name = member.getProfileImgURL();
        completeTransaction(true);
        TransactionSynchronizationManager.initSynchronization();

        service.delete(1L);
        service.delete(1L);
        assertNull(member.getProfileImgURL());
        assertNotNull(readFile(name));
        completeTransaction(true);
        TransactionSynchronizationManager.initSynchronization();
        assertThrows(FileNotFoundException.class, () -> readFile(name));
    }

    @Test
    void saveFailurePreservesPreviousAddress() throws Exception {
        Member member = activeMember();
        String previousFile = "profiles/1_550e8400-e29b-41d4-a716-446655440000.png";
        member.changeProfileImgURL(previousFile);
        FileStorage storage = mock(FileStorage.class);
        doThrow(new IllegalStateException("unavailable")).when(storage).save(anyString(), any(), anyString());
        ProfileImageService service = service(member, storage);
        assertThrows(IllegalStateException.class, () -> service.upload(1L, png(10, 10)));
        assertEquals(previousFile, member.getProfileImgURL());
    }

    @Test
    void cleanupFailureDoesNotTurnCommitIntoFailure() throws Exception {
        Member member = activeMember();
        String storedFile = "profiles/1_550e8400-e29b-41d4-a716-446655440000.png";
        member.changeProfileImgURL(storedFile);
        FileStorage storage = mock(FileStorage.class);
        doThrow(new IllegalStateException("unavailable")).when(storage).delete(anyString());
        ProfileImageService service = service(member, storage);
        service.delete(1L);

        assertDoesNotThrow(() -> completeTransaction(true));
        org.mockito.Mockito.verify(storage).delete(storedFile);
        TransactionSynchronizationManager.initSynchronization();
        assertNull(member.getProfileImgURL());
    }

    @Test
    void rejectsInvalidDbAddressesBeforeStorage() {
        FileStorage storage = mock(FileStorage.class);
        Member member = activeMember();
        ProfileImageService service = service(member, storage);
        for (String name : List.of("../secret.png", "profiles/1_bad.png", "profiles/0_550e8400-e29b-41d4-a716-446655440000.png",
                "profiles/2_550e8400-e29b-41d4-a716-446655440000.png", "https://other-host/secret.png")) {
            member.changeProfileImgURL(name);
            assertThrows(FileNotFoundException.class, () -> service.getImage(1L));
        }
        verifyNoInteractions(storage);
    }

    @Test
    void rejectsOversizedAndEmptyUploadsWithoutSaving() {
        FileStorage storage = mock(FileStorage.class);
        ProfileImageService service = service(activeMember(), storage);
        assertThrows(BusinessException.class, () -> service.upload(1L,
                new MockMultipartFile("file", new byte[5 * 1024 * 1024 + 1])));
        assertThrows(BusinessException.class, () -> service.upload(1L, new MockMultipartFile("file", new byte[0])));
        verifyNoInteractions(storage);
    }

    private Member activeMember() {
        return new Member("user@example.com", "hashed", "user", Role.USER, Instant.EPOCH);
    }

    private ProfileImageService localService(Member member) {
        return service(member, new LocalFileStorage(directory));
    }

    private ProfileImageService service(Member member, FileStorage storage) {
        MemberRepository repository = mock(MemberRepository.class);
        when(repository.findWithLockById(1L)).thenReturn(Optional.of(member));
        when(repository.findById(1L)).thenReturn(Optional.of(member));
        ProfileImageService service = new ProfileImageService(repository, storage);
        ReflectionTestUtils.setField(service, "profileImageURL", "http://localhost:8080");
        return service;
    }

    private MockMultipartFile png(int width, int height) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "png", output);
        return new MockMultipartFile("file", "untrusted-name.jpg", "text/plain", output.toByteArray());
    }

    private byte[] readFile(String fileName) throws FileNotFoundException {
        return new LocalFileStorage(directory).read(fileName);
    }

    /** 실제 DB 커밋이 아니라 등록한 콜백의 동작만 확인한다. */
    private void completeTransaction(boolean committed) {
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        if (committed) {
            synchronizations.forEach(TransactionSynchronization::afterCommit);
        }
        int status = committed ? TransactionSynchronization.STATUS_COMMITTED : TransactionSynchronization.STATUS_ROLLED_BACK;
        synchronizations.forEach(synchronization -> synchronization.afterCompletion(status));
        TransactionSynchronizationManager.clearSynchronization();
    }

    @BeforeEach
    void beginTransaction() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void endTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void rejectsHeaderOnlyImage() {
        MemberRepository memberRepository = mock(MemberRepository.class);
        Member member = new Member("user@example.com", "hashed", "user", Role.USER, Instant.EPOCH);
        when(memberRepository.findWithLockById(1L)).thenReturn(Optional.of(member));
        ProfileImageService service = new ProfileImageService(memberRepository, mock(FileStorage.class));
        ReflectionTestUtils.setField(service, "profileImageURL", "/members/profile-img");
        MockMultipartFile file = new MockMultipartFile("file", "photo.jpg", "image/jpeg",
                new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff});

        assertThrows(BusinessException.class, () -> service.upload(1L, file));
        assertNull(member.getProfileImgURL());
    }

    @Test
    void rejectsImageUploadAfterWithdrawal() throws Exception {
        MemberRepository memberRepository = mock(MemberRepository.class);
        Member member = new Member("user@example.com", "hashed", "user", Role.USER, Instant.EPOCH);
        ReflectionTestUtils.setField(member, "withdrawnAt", Instant.EPOCH);
        when(memberRepository.findWithLockById(1L)).thenReturn(Optional.of(member));
        MockMultipartFile file = png(10, 10);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> new ProfileImageService(memberRepository, mock(FileStorage.class)).upload(1L, file));
        assertEquals(ErrorCode.MEMBER_NOT_FOUND, exception.getErrorCode());
        assertNull(member.getProfileImgURL());
    }

    @Test
    void rejectsImageDeletionAfterWithdrawal() {
        MemberRepository memberRepository = mock(MemberRepository.class);
        Member member = new Member("user@example.com", "hashed", "user", Role.USER, Instant.EPOCH);
        ReflectionTestUtils.setField(member, "withdrawnAt", Instant.EPOCH);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(memberRepository.findWithLockById(1L)).thenReturn(Optional.of(member));

        assertThrows(BusinessException.class, () -> new ProfileImageService(memberRepository, mock(FileStorage.class)).delete(1L));
    }

}
