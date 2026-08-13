package com.dfkef.footballstock.feed.provider;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * 리플레이 픽스처 odds — <b>MVP 필수.</b> 픽스처 JSON에 구워진 odds를 읽는다.
 * <p>
 * 리플레이 경기(§8.1)는 이벤트뿐 아니라 그 경기의 실제 킥오프 전 odds도 JSON에
 * 함께 저장해 둔다. 재생 준비 단계에서 이 값을 읽어 스냅샷하면, 같은 픽스처를
 * 몇 번 재생해도 같은 {@code w}가 나온다 — 반복 테스트·밸런싱의 전제 조건.
 */
@Component
@RequiredArgsConstructor
public class ReplayFixtureOddsProvider implements FixtureOddsProvider {

    private final ReplayFixtureFileReader fixtureFileReader;

    @Override
    public String providerKey() {
        return "REPLAY";
    }

    /**
     * 픽스처 JSON에서 구워진 odds를 읽는다.
     * <p>
     * odds 블록이 없는 픽스처면 empty — 호출부({@code ReplayBasedSyncService})가
     * Elo 폴백 또는 관리자 수기로 넘긴다.
     *
     * @param fixtureFileName {@code resources/replay/} 아래 파일 이름
     * @return JSON에 구워진 킥오프 전 odds. 없으면 empty
     */
    public Optional<OddsQuote> readFromFixtureFile(String fixtureFileName) {
        // 공통 Reader를 통해 검증된 픽스처 JSON을 읽는다.
        JsonNode root = fixtureFileReader.read(fixtureFileName);
        JsonNode odds = root.path("odds");

        // odds가 없는 리플레이는 호출부가 수기 입력이나 폴백으로 이어갈 수 있게 비워 둔다.
        if (odds.isMissingNode() || odds.isNull()) {
            return Optional.empty();
        }

        // 파일에 동결된 세 배당률을 공통 OddsQuote로 변환한다.
        return Optional.of(new OddsQuote(
                odds.path("homeWinOddsMilli").asLong(),
                odds.path("drawOddsMilli").asLong(),
                odds.path("awayWinOddsMilli").asLong()
        ));
    }

}
