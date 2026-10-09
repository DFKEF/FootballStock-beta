package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.provider.dto.ReplayRatingSnapshot;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.player.domain.MatchSide;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * 리플레이 픽스처 스탯 라인 — <b>MVP 필수.</b> {@code ReplayFixtureOddsProvider}의 스탯판.
 * <p>
 * {@code ReplayProvider}가 재생하는 것과 같은 보관 파일 {@code {externalFixtureId}.json}의
 * {@code stats} 블록을 읽는다. 이벤트가 타임라인이라면 이 블록은 FT 요약이다 (D45) —
 * 같은 픽스처를 몇 번 재생해도 같은 배당이 나오려면 스탯도 파일에 구워져 있어야 한다.
 *
 * <pre>
 * "stats": [
 *   {"externalPlayerId": 1100, "externalTeamId": 50, "minutes": 89, "goals": 3, "assists": 0,
 *    "ratingMilli": 9300, "redCards": 0, "teamSide": "HOME"}
 * ]
 * </pre>
 * <p>
 * <b>호출하는 곳</b> — {@code ReplayBasedSyncService.prepareFromFixtureFile}({@code stats} → 배당 대상 명단),
 * {@code ReplayProvider.start}({@code stats} → 재생 끝 최종 스탯, {@code ratingSnapshots} → 봇 평점 큐).
 */
@Component
@RequiredArgsConstructor
public class ReplayMatchStatProvider implements MatchStatProvider {

    private final ReplayFixtureFileReader fixtureFileReader;

    @Override
    public String providerKey() {
        return "REPLAY";
    }

    /**
     * 픽스처 JSON에서 구워진 스탯 라인을 읽는다.
     * <p>
     * {@code stats} 블록이 없는 픽스처면 빈 목록 — 호출부가 관리자 수기 입력으로 넘긴다.
     * 평점은 {@code null}을 그대로 보존한다. 중립값 6.5로 채울지는
     * {@code StatIngestService}가 정한다.
     *
     * @param fixtureFileName 업로드로 보관한 파일 이름
     * @return 그 경기에 구워진 선수별 스탯 라인 (결장자 포함)
     */
    public List<StatLine> readFromFixtureFile(String fixtureFileName) {
        return readStatLineList(fixtureFileReader.read(fixtureFileName).path("stats"));
    }

    /**
     * JSON에 명시한 평점 스냅샷({@code ratingSnapshots})을 파일에 적힌 순서대로 읽는다.
     * <p>
     * 분 순서로 다시 정렬하지 않는다. {@code ReplayProvider}가 이 순서를 그대로 큐로 쓰므로 파일에 분 순서로 적어 둔다.
     * 블록이 없으면 빈 목록이다.
     *
     * @param fixtureFileName 업로드로 보관한 파일 이름
     * @return 파일 순서 그대로의 평점 스냅샷 목록
     */
    public List<ReplayRatingSnapshot> readRatingSnapshotList(String fixtureFileName) {
        JsonNode root = fixtureFileReader.read(fixtureFileName);
        return root.path("ratingSnapshots").valueStream()
                .map(snapshot -> new ReplayRatingSnapshot(
                        snapshot.path("ratingSnapshotId").asString(),
                        snapshot.path("minute").asInt(),
                        readStatLineList(snapshot.path("stats"))))
                .toList();
    }

    /**
     * {@code stats} 형태의 배열을 {@link StatLine} 목록으로 바꾼다. {@code ratingMilli}가 숫자가 아니면 {@code null}로 보존한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #readFromFixtureFile}(최종 스탯), {@link #readRatingSnapshotList}(스냅샷별 스탯).
     * {@code teamSide}가 {@code HOME}·{@code AWAY}가 아니면 {@code MatchSide.valueOf}가 예외를 던진다.
     */
    private List<StatLine> readStatLineList(JsonNode statsNode) {
        // stats 블록의 선수 행을 배당·봇 경로가 공유하는 StatLine으로 변환한다.
        return statsNode.valueStream()
                .map(item -> new StatLine(
                        item.path("externalPlayerId").asLong(),
                        item.path("externalTeamId").asLong(),
                        item.path("minutes").asInt(),
                        item.path("goals").asInt(),
                        item.path("assists").asInt(),
                        item.path("ratingMilli").isNumber() ? item.path("ratingMilli").asInt() : null,
                        item.path("redCards").asInt(),
                        MatchSide.valueOf(item.path("teamSide").asString())))
                .toList();
    }


}
