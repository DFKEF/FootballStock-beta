package com.dfkef.footballstock.global.storage;

import com.azure.core.util.Context;
import com.azure.storage.blob.BlobClient;
import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.models.BlobHttpHeaders;
import com.azure.storage.blob.models.BlobRequestConditions;
import com.azure.storage.blob.models.BlobStorageException;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;

/** Azure의 비공개 컨테이너에 파일을 저장한다. 컨테이너는 배포 설정에서 지정한다. */
public class AzureFileStorage implements FileStorage {

    private final BlobContainerClient storage;

    /** 만드는 곳: {@code FileStorageConfig}({@code file.storage.type=AZURE}). */
    public AzureFileStorage(BlobContainerClient storage) {
        this.storage = storage;
    }

    /** 내용과 MIME 유형을 함께 저장하고 기존 파일은 덮어쓰지 않는다. */
    @Override
    public void save(String fileName, byte[] content, String contentType) {
        BlobClient blob = blob(fileName);
        BlobHttpHeaders headers = new BlobHttpHeaders().setContentType(contentType);

        // setIfNoneMatch("*"): 같은 이름의 파일이 이미 있으면 Azure가 저장을 거절한다.
        BlobRequestConditions conditions = new BlobRequestConditions().setIfNoneMatch("*");

        // 쓰지 않는 인자(메타데이터·접근 등급·MD5·타임아웃)는 null이다.
        blob.getBlockBlobClient().uploadWithResponse(
                new ByteArrayInputStream(content),
                content.length,
                headers,
                null,
                null,
                null,
                conditions,
                null,
                Context.NONE);
    }

    /** 404만 파일 없음으로 변환하며 인증·통신 오류는 그대로 전달한다. */
    @Override
    public byte[] read(String fileName) throws FileNotFoundException {
        BlobClient blob = blob(fileName);
        try {
            return blob.downloadContent().toBytes();
        } catch (BlobStorageException exception) {
            if (exception.getStatusCode() == 404) {
                throw new FileNotFoundException(fileName);
            }
            throw exception;
        }
    }

    /** 이미 지워진 파일은 성공으로 처리한다. 그 밖의 오류는 숨기지 않는다. */
    @Override
    public void delete(String fileName) {
        blob(fileName).deleteIfExists();
    }

    /*
        PRIVATE
     */

    /** 공통 경로 검사를 마친 뒤 컨테이너의 파일 클라이언트를 얻는다. */
    private BlobClient blob(String fileName) {
        FileStorage.validatePath(fileName);
        return storage.getBlobClient(fileName);
    }
}
