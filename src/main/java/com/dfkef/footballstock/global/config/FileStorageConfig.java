package com.dfkef.footballstock.global.config;

import lombok.extern.slf4j.Slf4j;
import com.dfkef.footballstock.global.storage.GcsFileStorage;
import com.dfkef.footballstock.global.storage.FileStorage;
import com.dfkef.footballstock.global.storage.FileStorageType;
import com.dfkef.footballstock.global.storage.LocalFileStorage;
import com.google.cloud.storage.StorageOptions;
import com.google.auth.oauth2.GoogleCredentials;
import java.io.IOException;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 저장소 선택은 여기서만 수행한다. LOCAL에서는 GCP 인증이나 클라이언트를 초기화하지 않는다.
 * <p><b>설정</b>
 * <ul>
 *   <li>{@code file.storage.type}: {@code LOCAL}(기본) 또는 {@code GCS}</li>
 *   <li>{@code file.storage.local-directory}: LOCAL 저장 폴더(기본 {@code ./uploads})</li>
 *   <li>{@code file.storage.bucket}: GCS 버킷 이름. GCS면 비어 있으면 기동이 실패한다</li>
 * </ul>
 * GCS 인증은 애플리케이션 기본 자격 증명(ADC)을 쓴다. 자격 증명이 없으면 기동이 실패한다.
 */
@Configuration
@Slf4j
public class FileStorageConfig {

    @Bean
    public FileStorage fileStorage(
            @Value("${file.storage.type:LOCAL}") FileStorageType type,
            @Value("${file.storage.local-directory:./uploads}") String directory,
            @Value("${file.storage.bucket:}") String bucket) {
        log.info("File storage selected. type={}", type);

        return switch (type) {
            case LOCAL -> new LocalFileStorage(Path.of(directory));
            case GCS -> {
                if (bucket.isBlank()) {
                    throw new IllegalStateException("GCS file storage bucket is required");
                }
                try {
                    yield new GcsFileStorage(StorageOptions.newBuilder()
                            .setCredentials(GoogleCredentials.getApplicationDefault()).build().getService(), bucket);
                } catch (IOException exception) {
                    throw new IllegalStateException("GCS file storage credentials are required", exception);
                }
            }
        };
    }
}
