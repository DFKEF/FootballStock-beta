package com.dfkef.footballstock.feed.provider;

import java.io.IOException;
import java.io.InputStream;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** {@code resources/replay/} 아래의 픽스처 JSON을 검증하고 읽는 공통 진입점. */
@Component
@RequiredArgsConstructor
public class ReplayFixtureFileReader {

    private final ObjectMapper objectMapper;

    public JsonNode read(String fixtureFileName) {
        // replay 디렉터리 밖의 리소스를 가리킬 수 있는 파일 이름을 입구에서 차단한다.
        if (fixtureFileName == null || fixtureFileName.isBlank()
                || fixtureFileName.contains("..")
                || fixtureFileName.contains("/")
                || fixtureFileName.contains("\\")) {
            throw new IllegalArgumentException("invalid replay fixture file name");
        }

        // 검증된 픽스처 파일을 열어 모든 replay 소비자가 공유할 JSON 트리로 변환한다.
        ClassPathResource resource = new ClassPathResource("replay/" + fixtureFileName);
        try (InputStream inputStream = resource.getInputStream()) {
            return objectMapper.readTree(inputStream);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Failed to read replay fixture: " + fixtureFileName,
                    exception
            );
        }
    }
}
