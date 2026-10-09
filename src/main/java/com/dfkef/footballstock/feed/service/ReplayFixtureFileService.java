package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.domain.ReplayFixtureFile;
import com.dfkef.footballstock.feed.dto.AdminReplayResponse;
import com.dfkef.footballstock.feed.provider.ReplayFixtureFileNormalizer;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.repository.ReplayFixtureFileRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 리플레이 경기 JSON 업로드를 검증하고, 경기 준비와 재생 시작이 다시 읽을 수 있게 보관한다.
 * <p>
 * 보관 이름은 JSON의 {@code externalFixtureId}로 정한 {@code {externalFixtureId}.json}이다 —
 * {@code ReplayProvider}가 경기의 외부 번호로 파일을 찾기 때문이다.
 * 같은 경기를 다른 내용으로 다시 올리면 거절한다 (D31). 기존에 odds·외부 번호 없이 보관된 파일은
 * 같은 원본을 다시 올릴 때 빠진 값만 보완할 수 있다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReplayFixtureFileService {

    private final ReplayFixtureFileRepository replayFixtureFileRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final ReplayFixtureFileNormalizer replayFixtureFileNormalizer;

    /** 업로드해 보관 중인 리플레이 경기 파일을 최근 업로드 순서로 조회한다. */
    @Transactional(readOnly = true)
    public List<AdminReplayResponse.File> getFiles() {

        // DB 조회를 먼저 끝낸 뒤 각 JSON에서 화면에 필요한 경기 정보만 꺼낸다.
        List<ReplayFixtureFile> fixtureFileList =
                replayFixtureFileRepository.findAllByOrderByUploadedAtDescIdDesc();

        return fixtureFileList.parallelStream()
                .map(fixtureFile -> {
                    JsonNode root = objectMapper.readTree(fixtureFile.getContent());
                    return new AdminReplayResponse.File(
                            fixtureFile.getFileName(),
                            root.path("externalFixtureId").asString(),
                            root.path("competition").asString(),
                            root.path("homeTeam").asString(),
                            root.path("awayTeam").asString(),
                            root.path("events").size(),
                            root.has("odds") && root.path("odds").isObject(),
                            fixtureFile.getUploadedAt()
                    );
                })
                .toList();
    }

    /**
     * 업로드한 리플레이 경기 JSON을 보관한다.
     * <p>
     * 여기서는 JSON 형식과 경기 번호를 확인한다. 파일에 odds가 없으면 관리자가 입력한
     * 1X2 odds를 합쳐 보관한다.
     * 경기 정보 검증은 경기 준비가, 이벤트 검증은 재생 시작이 맡는다.
     * <p>
     * <b>호출하는 곳</b> — {@code AdminReplayController.uploadFixtureFile}({@code POST /api/admin/replay/files}).
     *
     * @param fixtureFile 리플레이 경기 JSON 파일
     * @param odds 파일에 odds가 없을 때 사용할 수기 1X2 배당률
     * @return 경기 준비에 넘길 보관 파일 이름. 같은 내용을 다시 올리면 기존 이름을 그대로 돌려준다
     */
    @Transactional
    public String upload(MultipartFile fixtureFile, OddsQuote odds) {

        // 업로드 경계에서 빈 파일과 JSON이 아닌 내용을 거절한다.
        JsonNode root = replayFixtureFileNormalizer.normalize(readFixtureJson(fixtureFile));

        // 재생이 경기 외부 번호로 파일을 찾으므로 보관 이름을 JSON의 경기 번호로 정한다.
        String externalFixtureId = root.path("externalFixtureId").asString();
        if (externalFixtureId.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REPLAY_FIXTURE_FILE);
        }
        String fileName = externalFixtureId + ".json";

        // 파일 자체에 odds가 없으면 같은 업로드 요청으로 받은 수기 값을 합친다.
        if (!(root instanceof ObjectNode fixtureRoot)) {
            throw new BusinessException(ErrorCode.INVALID_REPLAY_FIXTURE_FILE);
        }
        if (!fixtureRoot.has("odds") || fixtureRoot.path("odds").isNull()) {
            if (odds == null) {
                throw new BusinessException(ErrorCode.INVALID_REPLAY_FIXTURE_FILE);
            }
            putOdds(fixtureRoot, odds);
        }
        ObjectNode completedRoot = (ObjectNode) objectMapper.readTree(
                objectMapper.writeValueAsString(fixtureRoot));

        /*
            같은 이름이 이미 보관돼 있으면 내용을 비교한다.
                - 같은 내용이면 다시 올린 것으로 보고 기존 이름을 돌려준다.
                - 다른 내용이면 준비 때 읽은 odds·명단과 재생 때 읽는 이벤트가 어긋날 수 있어 거절한다.
                - DB가 공백·키 순서를 정리해 저장하므로 글자가 아니라 JSON 값으로 비교한다.
         */
        Optional<ReplayFixtureFile> storedFile = replayFixtureFileRepository.findByFileName(fileName);
        if (storedFile.isPresent()) {
            JsonNode storedRoot = replayFixtureFileNormalizer.normalize(
                    objectMapper.readTree(storedFile.get().getContent()));
            if (!storedRoot.equals(completedRoot)) {
                if (!storedRoot.equals(withoutMissingFields(completedRoot, storedRoot))) {
                    throw new BusinessException(ErrorCode.REPLAY_FIXTURE_FILE_CONFLICT);
                }
                completeMissingFields(fileName, completedRoot);
            }
            return fileName;
        }

        // 처음 올라온 경기 파일을 보관한다.
        replayFixtureFileRepository.save(ReplayFixtureFile.builder()
                .fileName(fileName)
                .content(objectMapper.writeValueAsString(completedRoot))
                .uploadedAt(clock.instant())
                .build());
        log.info("Replay fixture file stored. fileName={}, bytes={}", fileName, fixtureFile.getSize());
        return fileName;
    }

    /** 같은 경기 JSON을 다시 올렸을 때 이전 형식에서 빠진 odds·외부 번호만 채운다. 호출: {@link #upload}(보관본과 빠진 값만 다를 때). */
    private void completeMissingFields(String fileName, ObjectNode completedRoot) {
        ReplayFixtureFile storedFile = replayFixtureFileRepository.findWithLockByFileName(fileName)
                .orElseThrow(() -> new IllegalStateException("Replay fixture file not found: " + fileName));
        JsonNode storedRoot = replayFixtureFileNormalizer.normalize(
                objectMapper.readTree(storedFile.getContent()));
        if (!(storedRoot instanceof ObjectNode)) {
            throw new BusinessException(ErrorCode.INVALID_REPLAY_FIXTURE_FILE);
        }
        // 행을 잠근 뒤에도 기존에 확정된 값이 달라졌다면 내용을 덮어쓰지 않는다.
        if (storedRoot.equals(completedRoot)) {
            return;
        }
        if (!storedRoot.equals(withoutMissingFields(completedRoot, storedRoot))) {
            throw new BusinessException(ErrorCode.REPLAY_FIXTURE_FILE_CONFLICT);
        }
        storedFile.completeMissingFields(objectMapper.writeValueAsString(completedRoot));
    }

    /**
     * 새 JSON에서 보관본에 없거나 {@code null}이던 보완 대상 칸만 보관본 모양으로 되돌린 복사본을 만든다.
     * <p>
     * 이 복사본이 보관본과 같으면 "다른 값은 모두 같고 빠진 칸만 새로 채운다"는 뜻이라 보완을 허용한다.
     * 보완 대상은 {@code odds}와 대회·홈·원정 외부 번호 네 칸이다. 호출: {@link #upload}, {@link #completeMissingFields}.
     *
     * @param completedRoot 새로 올린(odds까지 합친) JSON
     * @param storedRoot 보관 중인 JSON
     * @return 비교용 복사본. 원본은 바꾸지 않는다
     */
    private ObjectNode withoutMissingFields(ObjectNode completedRoot, JsonNode storedRoot) {
        ObjectNode matchingRoot = completedRoot.deepCopy();
        for (String fieldName : List.of("odds", "externalCompetitionId",
                "homeExternalTeamId", "awayExternalTeamId")) {
            if (!storedRoot.has(fieldName)) {
                matchingRoot.remove(fieldName);
            } else if (storedRoot.path(fieldName).isNull()) {
                matchingRoot.putNull(fieldName);
            }
        }
        return matchingRoot;
    }

    /** 관리자가 입력한 1X2 odds를 파일과 같은 {@code odds} 객체 모양(×1,000 정수)으로 넣는다. 호출: {@link #upload}. */
    private void putOdds(ObjectNode root, OddsQuote odds) {
        ObjectNode oddsNode = root.putObject("odds");
        oddsNode.put("homeWinOddsMilli", odds.homeWinOddsMilli());
        oddsNode.put("drawOddsMilli", odds.drawOddsMilli());
        oddsNode.put("awayWinOddsMilli", odds.awayWinOddsMilli());
    }

    /**
     * 업로드 파일을 JSON 트리로 읽는다. 비었거나 JSON이 아니면 {@code INVALID_REPLAY_FIXTURE_FILE}로 거절한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #upload}.
     */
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
