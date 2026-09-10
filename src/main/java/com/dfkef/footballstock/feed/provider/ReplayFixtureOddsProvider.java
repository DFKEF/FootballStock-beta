package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * <h2>리플레이 JSON에 저장된 킥오프 전 배당률을 읽는다.</h2>
 *
 * <p>리플레이 경기는 이벤트와 실제 킥오프 전 배당률을 함께 보관한다.<br>
 * 같은 파일을 다시 재생해도 동일한 {@code w}가 나오므로 테스트와 밸런싱 결과를 재현할 수 있다.</p>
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
     * <h4>픽스처 JSON에서 저장된 배당률을 읽는다.</h4>
     *
     * <p>배당률 블록이 없으면 빈 값을 반환한다.<br>
     * {@code ReplayBasedSyncService}는 빈 값을 경기 등록 거부로 처리한다.</p>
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
