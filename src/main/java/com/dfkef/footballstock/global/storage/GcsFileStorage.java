package com.dfkef.footballstock.global.storage;

import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageException;
import java.io.FileNotFoundException;

/** 호출자가 정한 경로로 비공개 버킷에 파일을 저장한다. 인증은 Config가 만든 ADC 클라이언트가 담당한다. */
public class GcsFileStorage implements FileStorage {

    private final Storage storage;
    private final String bucket;

    /** 만드는 곳: {@code FileStorageConfig}({@code file.storage.type=GCS}). */
    public GcsFileStorage(Storage storage, String bucket) {
        this.storage = storage;
        this.bucket = bucket;
    }

    /** 같은 이름의 객체가 이미 있으면 GCS가 거절한다({@code doesNotExist}). */
    @Override
    public void save(String fileName, byte[] content, String contentType) {
        BlobInfo blob = BlobInfo.newBuilder(blobId(fileName)).setContentType(contentType).build();
        storage.create(blob, content, Storage.BlobTargetOption.doesNotExist());
    }

    /** 객체가 없거나 GCS가 404를 주면 {@code FileNotFoundException}, 그 밖의 오류는 그대로 던진다. */
    @Override
    public byte[] read(String fileName) throws FileNotFoundException {
        try {
            Blob blob = storage.get(blobId(fileName));
            if (blob == null) {
                throw new FileNotFoundException(fileName);
            }
            return blob.getContent();
        } catch (StorageException exception) {
            if (exception.getCode() == 404) {
                throw new FileNotFoundException(fileName);
            }
            throw exception;
        }
    }

    /** 404만 이미 지워진 것으로 보고 무시한다. */
    @Override
    public void delete(String fileName) {
        try {
            storage.delete(blobId(fileName));
        } catch (StorageException exception) {
            if (exception.getCode() != 404) {
                throw exception;
            }
        }
    }

    /** 경로를 검사한 뒤 이 버킷의 객체 ID로 바꾼다. */
    private BlobId blobId(String fileName) {
        FileStorage.validatePath(fileName);
        return BlobId.of(bucket, fileName);
    }
}
