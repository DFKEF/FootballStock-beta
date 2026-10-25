package com.dfkef.footballstock.global.storage;

import com.oracle.bmc.model.BmcException;
import com.oracle.bmc.objectstorage.ObjectStorage;
import com.oracle.bmc.objectstorage.requests.DeleteObjectRequest;
import com.oracle.bmc.objectstorage.requests.GetObjectRequest;
import com.oracle.bmc.objectstorage.requests.PutObjectRequest;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * OCI Object Storage에 파일을 저장한다. namespace·버킷·인증은 Config가 지정한다.
 * <p>{@code AutoCloseable}이라 Spring이 애플리케이션 종료 때 {@link #close}를 불러 SDK 연결을 정리한다.
 */
public class OracleFileStorage implements FileStorage, AutoCloseable {

    private final ObjectStorage storage;
    private final String namespace;
    private final String bucket;

    /** 만드는 곳: {@code FileStorageConfig}({@code file.storage.type=ORACLE}). */
    public OracleFileStorage(ObjectStorage storage, String namespace, String bucket) {
        this.storage = storage;
        this.namespace = namespace;
        this.bucket = bucket;
    }

    /** 같은 경로의 기존 객체를 덮어쓰지 않고 새 파일만 저장한다. */
    @Override
    public void save(String fileName, byte[] content, String contentType) {
        FileStorage.validatePath(fileName);

        // ifNoneMatch("*"): 같은 이름의 객체가 이미 있으면 OCI가 저장을 거절한다.
        PutObjectRequest request = PutObjectRequest.builder()
                .namespaceName(namespace)
                .bucketName(bucket)
                .objectName(fileName)
                .contentType(contentType)
                .contentLength((long) content.length)
                .ifNoneMatch("*")
                .putObjectBody(new ByteArrayInputStream(content))
                .build();
        storage.putObject(request);
    }

    /** 응답 스트림은 닫고, 404만 파일 없음으로 변환한다. */
    @Override
    public byte[] read(String fileName) throws FileNotFoundException {
        FileStorage.validatePath(fileName);
        GetObjectRequest request = GetObjectRequest.builder()
                .namespaceName(namespace)
                .bucketName(bucket)
                .objectName(fileName)
                .build();
        try (InputStream content = storage.getObject(request).getInputStream()) {
            return content.readAllBytes();
        } catch (BmcException exception) {
            if (exception.getStatusCode() == 404) {
                throw new FileNotFoundException(fileName);
            }
            throw exception;
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to read stored file", exception);
        }
    }

    /** 404만 이미 지워진 것으로 처리한다. 그 밖의 오류는 숨기지 않는다. */
    @Override
    public void delete(String fileName) {
        FileStorage.validatePath(fileName);
        DeleteObjectRequest request = DeleteObjectRequest.builder()
                .namespaceName(namespace)
                .bucketName(bucket)
                .objectName(fileName)
                .build();
        try {
            storage.deleteObject(request);
        } catch (BmcException exception) {
            if (exception.getStatusCode() != 404) {
                throw exception;
            }
        }
    }

    /** 애플리케이션 종료 시 SDK 연결을 해제한다. */
    @Override
    public void close() throws Exception {
        storage.close();
    }
}
