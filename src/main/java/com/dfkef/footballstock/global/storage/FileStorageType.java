package com.dfkef.footballstock.global.storage;

/** file.storage.type에서 선택하는 파일 저장 방식. 읽는 곳: {@code FileStorageConfig}. */
public enum FileStorageType {
    /** 서버 로컬 디렉터리. 기본값. */
    LOCAL,
    /** Google Cloud Storage 버킷. */
    GCS,
    /** Amazon S3 버킷. */
    AWS,
    /** Azure Blob Storage 컨테이너. */
    AZURE,
    /** Oracle Cloud Infrastructure Object Storage 버킷. */
    ORACLE
}
