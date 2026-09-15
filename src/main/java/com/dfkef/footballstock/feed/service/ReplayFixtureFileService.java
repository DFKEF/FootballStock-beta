package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.domain.ReplayFixtureFile;
import com.dfkef.footballstock.feed.repository.ReplayFixtureFileRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.io.IOException;
import java.time.Clock;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 리플레이 경기 JSON 업로드를 검증하고, 경기 준비와 재생 시작이 다시 읽을 수 있게 보관한다.
 * <p>
 * 보관 이름은 JSON의 {@code externalFixtureId}로 정한 {@code {externalFixtureId}.json}이다 —
 * {@code ReplayProvider}가 경기의 외부 번호로 파일을 찾기 때문이다.
 * 한 번 보관한 파일은 고치지 않는다. 같은 경기를 다른 내용으로 다시 올리면 거절한다 (D31).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReplayFixtureFileService {

    private final ReplayFixtureFileRepository replayFixtureFileRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /**
     * 업로드한 리플레이 경기 JSON을 보관한다.
     * <p>
     * 여기서는 JSON 형식과 경기 번호만 확인한다. 경기 정보·odds 검증은 경기 준비가,
     * 이벤트 검증은 재생 시작이 맡는다.
     *
     * @param fixtureFile 리플레이 경기 JSON 파일
     * @return 경기 준비에 넘길 보관 파일 이름. 같은 내용을 다시 올리면 기존 이름을 그대로 돌려준다
     */
    @Transactional
    public String upload(MultipartFile fixtureFile) {

        // 업로드 경계에서 빈 파일과 JSON이 아닌 내용을 거절한다.
        JsonNode root = readFixtureJson(fixtureFile);

        // 재생이 경기 외부 번호로 파일을 찾으므로 보관 이름을 JSON의 경기 번호로 정한다.
        String externalFixtureId = root.path("externalFixtureId").asString();
        if (externalFixtureId.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REPLAY_FIXTURE_FILE);
        }
        String fileName = externalFixtureId + ".json";

        /*
            같은 이름이 이미 보관돼 있으면 내용을 비교한다.
                - 같은 내용이면 다시 올린 것으로 보고 기존 이름을 돌려준다.
                - 다른 내용이면 준비 때 읽은 odds·명단과 재생 때 읽는 이벤트가 어긋날 수 있어 거절한다.
                - DB가 공백·키 순서를 정리해 저장하므로 글자가 아니라 JSON 값으로 비교한다.
         */
        Optional<ReplayFixtureFile> storedFile = replayFixtureFileRepository.findByFileName(fileName);
        if (storedFile.isPresent()) {
            JsonNode storedRoot = objectMapper.readTree(storedFile.get().getContent());
            if (!storedRoot.equals(root)) {
                throw new BusinessException(ErrorCode.REPLAY_FIXTURE_FILE_CONFLICT);
            }
            return fileName;
        }

        // 처음 올라온 경기 파일을 보관한다.
        replayFixtureFileRepository.save(ReplayFixtureFile.builder()
                .fileName(fileName)
                .content(objectMapper.writeValueAsString(root))
                .uploadedAt(clock.instant())
                .build());
        log.info("Replay fixture file stored. fileName={}, bytes={}", fileName, fixtureFile.getSize());
        return fileName;
    }

    private JsonNode readFixtureJson(MultipartFile fixtureFile) {
        if (fixtureFile == null || fixtureFile.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_REPLAY_FIXTURE_FILE);
        }

        byte[] fixtureBytes;
        try {
            fixtureBytes = fixtureFile.getBytes();
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to read uploaded replay fixture file", exception);
        }

        try {
            return objectMapper.readTree(fixtureBytes);
        } catch (JacksonException exception) {
            throw new BusinessException(ErrorCode.INVALID_REPLAY_FIXTURE_FILE);
        }
    }
}
