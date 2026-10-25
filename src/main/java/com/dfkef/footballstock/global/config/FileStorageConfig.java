package com.dfkef.footballstock.global.config;

import lombok.extern.slf4j.Slf4j;
import com.dfkef.footballstock.global.storage.GcsFileStorage;
import com.dfkef.footballstock.global.storage.FileStorage;
import com.dfkef.footballstock.global.storage.FileStorageType;
import com.dfkef.footballstock.global.storage.LocalFileStorage;
import com.dfkef.footballstock.global.storage.AwsFileStorage;
import com.dfkef.footballstock.global.storage.AzureFileStorage;
import com.dfkef.footballstock.global.storage.OracleFileStorage;
import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.storage.blob.BlobServiceClientBuilder;
import com.google.cloud.storage.StorageOptions;
import com.google.auth.oauth2.GoogleCredentials;
import com.oracle.bmc.auth.AbstractAuthenticationDetailsProvider;
import com.oracle.bmc.auth.ConfigFileAuthenticationDetailsProvider;
import com.oracle.bmc.auth.InstancePrincipalsAuthenticationDetailsProvider;
import com.oracle.bmc.objectstorage.ObjectStorageClient;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 저장소 선택은 여기서만 수행한다. 선택하지 않은 클라우드의 인증이나 클라이언트는 초기화하지 않는다.
 * <p><b>설정</b>
 * <ul>
 *   <li>{@code file.storage.type}: {@code LOCAL}, {@code GCS}, {@code AWS}, {@code AZURE}, {@code ORACLE}</li>
 *   <li>{@code file.storage.local-directory}: LOCAL 저장 폴더(기본 {@code ./uploads})</li>
 *   <li>{@code file.storage.bucket}: GCS·AWS·Oracle의 버킷 이름</li>
 *   <li>{@code file.storage.aws.region}: AWS 버킷 리전</li>
 *   <li>{@code file.storage.azure.endpoint}, {@code container}: Azure 계정 HTTPS 주소와 컨테이너 이름</li>
 *   <li>{@code file.storage.oracle.namespace}, {@code region}: OCI namespace와 버킷 리전</li>
 *   <li>{@code file.storage.oracle.config-file}, {@code profile}: OCI 인증 파일과 프로필.
 *       파일이 비어 있으면 OCI 인스턴스의 인증을 사용한다</li>
 * </ul>
 * GCS는 ADC, AWS는 SDK 기본 인증 체인, Azure는 DefaultAzureCredential을 사용한다.
 * 인증 정보는 코드에 넣지 않는다. 클라이언트 생성만으로 실제 저장 권한 검증이 완료되는 것은 아니다.
 */
@Configuration
@Slf4j
public class FileStorageConfig {

    @Value("${file.storage.aws.region:}")
    private String awsRegion = "";

    @Value("${file.storage.azure.endpoint:}")
    private String azureEndpoint = "";

    @Value("${file.storage.azure.container:}")
    private String azureContainer = "";

    @Value("${file.storage.oracle.namespace:}")
    private String oracleNamespace = "";

    @Value("${file.storage.oracle.region:}")
    private String oracleRegion = "";

    @Value("${file.storage.oracle.config-file:}")
    private String oracleConfigFile = "";

    @Value("${file.storage.oracle.profile:DEFAULT}")
    private String oracleProfile = "DEFAULT";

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
            case AWS -> {
                // 버킷과 리전이 모두 있어야 한다. 인증은 SDK 기본 인증 체인이 찾는다.
                requireSetting(bucket, "file.storage.bucket");
                requireSetting(awsRegion, "file.storage.aws.region");
                S3Client client = S3Client.builder()
                        .region(Region.of(awsRegion))
                        .build();
                log.info("AWS file storage configured. bucket={}, region={}", bucket, awsRegion);
                yield new AwsFileStorage(client, bucket);
            }
            case AZURE -> {
                /*
                    계정 주소와 컨테이너가 모두 있어야 한다.
                    주소는 https 계정 주소만 받는다. SAS 토큰 같은 query·사용자 정보가 붙은 주소는 거절한다
                 */
                requireSetting(azureEndpoint, "file.storage.azure.endpoint");
                requireSetting(azureContainer, "file.storage.azure.container");
                URI endpoint = URI.create(azureEndpoint);
                if (!"https".equalsIgnoreCase(endpoint.getScheme())
                        || endpoint.getHost() == null
                        || endpoint.getUserInfo() != null
                        || endpoint.getQuery() != null
                        || endpoint.getFragment() != null) {
                    throw new IllegalStateException("Azure storage endpoint must be an HTTPS account URL");
                }

                // 인증은 DefaultAzureCredential이 환경 변수·관리 ID·Azure CLI 로그인 등에서 찾는다.
                log.info("Azure file storage configured. host={}, container={}", endpoint.getHost(), azureContainer);
                yield new AzureFileStorage(new BlobServiceClientBuilder()
                        .endpoint(azureEndpoint)
                        .credential(new DefaultAzureCredentialBuilder().build())
                        .buildClient()
                        .getBlobContainerClient(azureContainer));
            }
            case ORACLE -> createOracleStorage(bucket);
        };
    }

    /*
        PRIVATE
     */

    /** OCI 인스턴스에서는 인스턴스 인증을, 외부 서버·개발 PC에서는 지정한 인증 파일을 쓴다. 호출: {@link #fileStorage}({@code ORACLE}). */
    private FileStorage createOracleStorage(String bucket) {
        // 저장 위치를 먼저 검증해 설정 누락을 인증 오류와 구분한다.
        requireSetting(bucket, "file.storage.bucket");
        requireSetting(oracleNamespace, "file.storage.oracle.namespace");
        requireSetting(oracleRegion, "file.storage.oracle.region");
        requireSetting(oracleProfile, "file.storage.oracle.profile");

        // 선택한 인증으로 클라이언트를 만들고 지정한 버킷 리전을 적용한다.
        try {
            AbstractAuthenticationDetailsProvider credentials;
            if (oracleConfigFile.isBlank()) {
                credentials = InstancePrincipalsAuthenticationDetailsProvider.builder().build();
            } else {
                credentials = new ConfigFileAuthenticationDetailsProvider(oracleConfigFile, oracleProfile);
            }
            ObjectStorageClient client = ObjectStorageClient.builder().build(credentials);
            client.setRegion(oracleRegion);
            log.info("Oracle file storage configured. bucket={}, region={}, authentication={}",
                    bucket, oracleRegion, oracleConfigFile.isBlank() ? "INSTANCE_PRINCIPAL" : "CONFIG_FILE");
            return new OracleFileStorage(client, oracleNamespace, bucket);
        } catch (IOException exception) {
            throw new IllegalStateException("Oracle file storage credentials could not be loaded", exception);
        }
    }

    /** 필수 설정을 임의의 주소·리전으로 대체하지 않고 기동 시 알려 준다. 호출: AWS·AZURE 분기, {@link #createOracleStorage}. */
    private void requireSetting(String value, String property) {
        if (value.isBlank()) {
            throw new IllegalStateException(property + " is required for the selected file storage");
        }
    }
}
