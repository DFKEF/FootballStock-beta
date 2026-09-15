package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.domain.ReplayFixtureFile;
import com.dfkef.footballstock.feed.repository.ReplayFixtureFileRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 업로드로 보관한 리플레이 경기 JSON을 보관 파일 이름으로 찾아 읽는 공통 진입점. */
@Component
@RequiredArgsConstructor
public class ReplayFixtureFileReader {

    private final ObjectMapper objectMapper;
    private final ReplayFixtureFileRepository replayFixtureFileRepository;

    public JsonNode read(String fixtureFileName) {
        // 찾을 이름이 없는 요청을 입구에서 차단한다.
        if (fixtureFileName == null || fixtureFileName.isBlank()) {
            throw new IllegalArgumentException("invalid replay fixture file name");
        }

        // 보관된 픽스처 파일을 찾아 모든 replay 소비자가 공유할 JSON 트리로 변환한다.
        ReplayFixtureFile fixtureFile = replayFixtureFileRepository.findByFileName(fixtureFileName)
                .orElseThrow(() -> new IllegalStateException(
                        "Replay fixture file not found: " + fixtureFileName));
        return objectMapper.readTree(fixtureFile.getContent());
    }
}
