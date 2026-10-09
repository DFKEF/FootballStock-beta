package com.dfkef.footballstock.global.storage;

import java.io.FileNotFoundException;

/**
 * Config가 선택한 파일 저장소. 파일 종류의 검증과 저장 경로 결정은 호출하는 서비스가 담당한다.
 * <p><b>왜 인터페이스인가</b>: 개발 PC는 로컬 폴더({@link LocalFileStorage}), 배포 서버는 GCS 버킷({@link GcsFileStorage})에 저장한다.
 * 쓰는 쪽은 어느 저장소인지 모르고 같은 상대 경로로만 다룬다.
 * <p><b>만드는 곳</b>: {@code FileStorageConfig}. <b>쓰는 곳</b>: {@code ProfileImageService}.
 */
public interface FileStorage {

    /** 새 파일을 저장한다. 기존 파일을 덮어쓰지 않는다. */
    void save(String fileName, byte[] content, String contentType);

    /** 파일 내용을 읽는다. 파일 없음과 저장소 장애를 구분한다. */
    byte[] read(String fileName) throws FileNotFoundException;

    /** 파일을 지운다. 이미 없으면 성공한 것으로 처리한다. */
    void delete(String fileName);

    /**
     * 두 저장 구현에서 같은 상대 경로만 허용한다. 폴더 이탈·절대 경로·빈 경로는 받지 않는다.
     * <p>역슬래시·콜론(Windows 경로)을 막고, {@code /}로 나눈 조각마다 빈 조각·{@code .}·{@code ..}을 막는다.
     */
    static void validatePath(String fileName) {
        if (fileName == null || fileName.isBlank() || fileName.contains("\\") || fileName.contains(":")) {
            throw new IllegalArgumentException("Invalid file storage path");
        }

        for (String part : fileName.split("/", -1)) {
            if (part.isBlank() || part.equals(".") || part.equals("..")) {
                throw new IllegalArgumentException("Invalid file storage path");
            }
        }
    }
}
