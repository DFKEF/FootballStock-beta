package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.domain.ReplayFixtureFile;
import com.dfkef.footballstock.feed.repository.ReplayFixtureFileRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 업로드로 보관한 리플레이 경기 JSON을 보관 파일 이름으로 찾아 읽는 공통 진입점.
 * <p>
 * <b>호출하는 곳</b> — {@code ReplayBasedSyncService.prepareFromFixtureFile}(경기 메타), {@code ReplayFixtureOddsProvider}({@code odds}),
 * {@code ReplayMatchStatProvider}({@code stats}·{@code ratingSnapshots}), {@code ReplayProvider.start}({@code events}).
 * 모두 DB의 같은 {@code ReplayFixtureFile} 행을 읽으므로 준비와 재생이 같은 내용을 본다(D31).
 */
@Component
@RequiredArgsConstructor
public class ReplayFixtureFileReader {

    private final ObjectMapper objectMapper;
    private final ReplayFixtureFileRepository replayFixtureFileRepository;

    /**
     * 보관 파일 이름({@code {externalFixtureId}.json})으로 리플레이 JSON을 찾아 트리로 읽는다.
     * <p>
     * 호출할 때마다 DB에서 다시 읽는다. 경기 준비 한 번에도 메타·odds·스탯 읽기로 여러 번 조회된다.
     *
     * @param fixtureFileName 업로드가 돌려준 보관 파일 이름
     * @return 파일 전체 JSON 트리
     * @throws IllegalArgumentException 이름이 비었을 때
     * @throws IllegalStateException 보관된 파일이 없을 때
     */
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
