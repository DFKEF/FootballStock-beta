package com.dfkef.footballstock.global.storage;

import java.io.FileNotFoundException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * AWS S3에 파일을 저장한다. 인증과 리전 선택은 Config에서 만든 클라이언트가 담당한다.
 * <p>{@code AutoCloseable}이라 Spring이 애플리케이션 종료 때 {@link #close}를 불러 SDK 연결을 정리한다.
 */
public class AwsFileStorage implements FileStorage, AutoCloseable {

    private final S3Client storage;
    private final String bucket;

    /** 만드는 곳: {@code FileStorageConfig}({@code file.storage.type=AWS}). */
    public AwsFileStorage(S3Client storage, String bucket) {
        this.storage = storage;
        this.bucket = bucket;
    }

    /** 동일 경로의 객체를 덮어쓰지 않는다. */
    @Override
    public void save(String fileName, byte[] content, String contentType) {
        FileStorage.validatePath(fileName);

        // ifNoneMatch("*"): 같은 이름의 객체가 이미 있으면 S3가 저장을 거절한다.
        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucket)
                .key(fileName)
                .contentType(contentType)
                .ifNoneMatch("*")
                .build();
        storage.putObject(request, RequestBody.fromBytes(content));
    }

    /** 404만 파일 없음으로 변환하며 인증·통신 오류는 그대로 전달한다. */
    @Override
    public byte[] read(String fileName) throws FileNotFoundException {
        FileStorage.validatePath(fileName);
        GetObjectRequest request = GetObjectRequest.builder()
                .bucket(bucket)
                .key(fileName)
                .build();
        try {
            return storage.getObjectAsBytes(request).asByteArray();
        } catch (S3Exception exception) {
            if (exception.statusCode() == 404) {
                throw new FileNotFoundException(fileName);
            }
            throw exception;
        }
    }

    /** 이미 없는 객체의 삭제는 성공으로 처리한다. 그 밖의 오류는 숨기지 않는다. */
    @Override
    public void delete(String fileName) {
        FileStorage.validatePath(fileName);
        DeleteObjectRequest request = DeleteObjectRequest.builder()
                .bucket(bucket)
                .key(fileName)
                .build();
        try {
            storage.deleteObject(request);
        } catch (S3Exception exception) {
            if (exception.statusCode() != 404) {
                throw exception;
            }
        }
    }

    /** 애플리케이션 종료 시 SDK 연결을 해제한다. */
    @Override
    public void close() {
        storage.close();
    }
}
