package com.dfkef.footballstock.global.storage;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** 설정된 로컬 디렉터리에 파일을 저장한다. 웹 정적 디렉터리로 노출하지 않는다. */
public class LocalFileStorage implements FileStorage {

    private final Path directory;

    /** 루트 디렉터리를 절대 경로로 고정하고 없으면 만든다. 만드는 곳: {@code FileStorageConfig}({@code file.storage.type=LOCAL}). */
    public LocalFileStorage(Path directory) {
        this.directory = directory.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.directory);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot initialize file storage directory", exception);
        }
    }

    /** 하위 폴더를 만들고 새 파일로만 쓴다. 쓰다가 실패하면 반쯤 쓴 파일을 지운다. */
    @Override
    public void save(String fileName, byte[] content, String contentType) {
        Path path = resolve(fileName);

        try {
            Files.createDirectories(path.getParent());
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot initialize file storage folder", exception);
        }

        // CREATE_NEW로 같은 경로의 기존 파일을 보존한다.
        try (OutputStream output = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW)) {
            try {
                output.write(content);
            } catch (IOException exception) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException cleanupException) {
                    exception.addSuppressed(cleanupException);
                }
                throw exception;
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot save file", exception);
        }
    }

    /** 파일이 없으면 {@code FileNotFoundException}, 그 밖의 입출력 오류는 서버 오류로 던진다. */
    @Override
    public byte[] read(String fileName) throws FileNotFoundException {
        try {
            return Files.readAllBytes(resolve(fileName));
        } catch (NoSuchFileException exception) {
            throw new FileNotFoundException(fileName);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read file", exception);
        }
    }

    /** 없는 파일은 그대로 성공으로 본다. */
    @Override
    public void delete(String fileName) {
        try {
            Files.deleteIfExists(resolve(fileName));
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot delete file", exception);
        }
    }

    /** 저장 경로는 설정된 루트 아래로 한정하고 심볼릭 링크를 통해 다른 폴더에 접근하지 않는다. */
    private Path resolve(String fileName) {
        // 경로 모양을 검사하고, 정규화한 결과가 루트 아래인지 다시 본다.
        FileStorage.validatePath(fileName);
        Path path = directory.resolve(fileName).normalize();
        if (!path.startsWith(directory) || path.equals(directory)) {
            throw new IllegalArgumentException("Invalid file storage path");
        }

        // 루트부터 한 단계씩 내려가며 심볼릭 링크가 끼어 있지 않은지 확인한다.
        Path current = directory;
        for (Path part : directory.relativize(path)) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) {
                throw new IllegalArgumentException("Symbolic links are not allowed in file storage");
            }
        }

        return path;
    }
}
