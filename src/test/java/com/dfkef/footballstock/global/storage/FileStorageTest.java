package com.dfkef.footballstock.global.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageException;
import com.dfkef.footballstock.global.config.FileStorageConfig;
import java.io.FileNotFoundException;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

/** 로컬 파일 작업과 GCS의 없음·장애 구분을 확인한다. 실제 버킷에는 접속하지 않는다. */
class FileStorageTest {

    @TempDir
    Path directory;

    @Test
    void bothStorageTypesRejectUnsafePaths() {
        Storage client = mock(Storage.class);
        List<FileStorage> storages = List.of(new LocalFileStorage(directory), new GcsFileStorage(client, "bucket"));
        for (FileStorage storage : storages) {
            for (String path : List.of("../outside", "/absolute", "a/../../b", "a\\b", "C:/outside", "a//b", "")) {
                assertThrows(IllegalArgumentException.class, () -> storage.save(path, new byte[]{1}, "text/plain"));
            }
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"files/image.png, image/png", "document.txt, text/plain"})
    void gcsSaveUsesCallerPathContentTypeAndNoOverwrite(String path, String contentType) {
        Storage client = mock(Storage.class);
        FileStorage storage = new GcsFileStorage(client, "private-bucket");
        byte[] content = {1, 2};
        storage.save(path, content, contentType);
        ArgumentCaptor<BlobInfo> blob = ArgumentCaptor.forClass(BlobInfo.class);
        ArgumentCaptor<Storage.BlobTargetOption> option = ArgumentCaptor.forClass(Storage.BlobTargetOption.class);
        verify(client).create(blob.capture(), eq(content), option.capture());
        assertEquals(path, blob.getValue().getName());
        assertEquals("private-bucket", blob.getValue().getBucket());
        assertEquals(contentType, blob.getValue().getContentType());
        assertEquals(Storage.BlobTargetOption.doesNotExist(), option.getValue());
        when(client.delete(BlobId.of("private-bucket", path)))
                .thenThrow(new StorageException(404, "missing"));
        assertDoesNotThrow(() -> storage.delete(path));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"image.png, image/png", "documents/sample.txt, text/plain"})
    void localSaveReadDeleteAndNoOverwrite(String path, String contentType) throws Exception {
        FileStorage storage = new LocalFileStorage(directory);
        byte[] content = {1, 2, 3};
        storage.save(path, content, contentType);
        assertArrayEquals(content, storage.read(path));
        assertThrows(IllegalStateException.class, () -> storage.save(path, new byte[]{4}, contentType));
        assertArrayEquals(content, storage.read(path));
        storage.delete(path);
        storage.delete(path);
        assertThrows(FileNotFoundException.class, () -> storage.read(path));
        assertThrows(IllegalArgumentException.class, () -> storage.save("../secret", content, "image/png"));
    }

    @Test
    void localConfigDoesNotRequireGcpCredentialsOrBucket() {
        FileStorage storage = new FileStorageConfig().fileStorage(FileStorageType.LOCAL, directory.toString(), "");
        assertInstanceOf(LocalFileStorage.class, storage);
        assertThrows(IllegalStateException.class,
                () -> new FileStorageConfig().fileStorage(FileStorageType.GCS, directory.toString(), ""));
    }

    @Test
    void gcsReadSeparatesMissingObjectFromFailure() throws Exception {
        Storage client = mock(Storage.class);
        FileStorage storage = new GcsFileStorage(client, "private-bucket");
        BlobId id = BlobId.of("private-bucket", "image.png");
        assertThrows(FileNotFoundException.class, () -> storage.read("image.png"));
        when(client.get(id)).thenThrow(new StorageException(503, "unavailable"));
        assertThrows(StorageException.class, () -> storage.read("image.png"));
        doThrow(new StorageException(404, "missing")).when(client).get(id);
        assertThrows(FileNotFoundException.class, () -> storage.read("image.png"));
        reset(client);
        Blob blob = mock(Blob.class);
        when(client.get(id)).thenReturn(blob);
        when(blob.getContent()).thenReturn(new byte[]{1});
        assertArrayEquals(new byte[]{1}, storage.read("image.png"));
    }
}
