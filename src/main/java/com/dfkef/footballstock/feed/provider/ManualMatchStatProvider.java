package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
import com.dfkef.footballstock.feed.provider.dto.ManualStatSnapshot;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.feed.service.StatIngestService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 관리자 수기 스탯 라인 — <b>MVP 필수.</b> {@code ManualProvider}(이벤트 수기 입력)의 스탯판.
 * <p>
 * 다른 두 구현과 달리 pull이 없다 — 스탯이 REST로 <b>밀려들어오기</b> 때문이다.
 * 라이브 데모에서 API 없이 경기 결과를 꾸며 배당까지 돌려볼 때 쓰는 게임마스터 도구다.
 * <p>
 * <b>호출하는 곳</b> — {@code AdminManualFeedController}({@code POST /api/admin/manual/fixtures/{fixtureId}/stats}·{@code /full-time}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ManualMatchStatProvider implements MatchStatProvider {

    private final StatIngestService statIngestService;
    private final BotInputLifecycle botInputLifecycle;
    private final Clock clock;

    @Override
    public String providerKey() {
        return "MANUAL";
    }

    /**
     * 관리자가 입력한 경기 하나의 스탯·평점 스냅샷을 수신한다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>평점 자연키와 스탯 목록이 비었는지 검사한다.</li>
     *   <li>{@code StatIngestService.ingest}로 배당 입력({@code player_match_stat})을 저장한다.</li>
     *   <li>같은 스탯의 팀·평점을 {@code BotInputLifecycle.updateRating}으로 봇 메모리에 넣는다. 같은 자연키가 다시 오면 처음 값만 유지된다.</li>
     * </ol>
     *
     * @param fixtureId 대상 경기 ID (내부 ID)
     * @param snapshot  명시적 평점 자연키와 결장자를 포함한 선수별 스탯
     */
    public void submitStats(long fixtureId, ManualStatSnapshot snapshot) {
        if (snapshot == null || snapshot.ratingSnapshotId() == null
                || snapshot.ratingSnapshotId().isBlank()) {
            throw new IllegalArgumentException("ratingSnapshotId is required for manual stats");
        }
        List<StatLine> statLineList = snapshot.statLineList();
        if (statLineList == null || statLineList.isEmpty()) {
            throw new IllegalArgumentException("statLineList is required for manual stats");
        }

        // 관리자가 보낸 경기 스탯을 배당 계산용 최종 입력으로 먼저 저장한다.
        statIngestService.ingest(fixtureId, statLineList);

        // 수기 입력 시점의 팀과 평점을 명시한 자연키 스냅샷으로 공급한다.
        Instant receivedAt = clock.instant();
        statLineList.forEach(statLine -> botInputLifecycle.updateRating(
                fixtureId,
                statLine.externalPlayerId(),
                statLine.externalTeamId(),
                statLine.ratingMilliForBot(),
                snapshot.ratingSnapshotId(),
                receivedAt
        ));
        log.info("Manual match stats submitted: fixtureId={}, ratingSnapshotId={}, statCount={}",
                fixtureId, snapshot.ratingSnapshotId(), statLineList.size());
    }

    /**
     * 수기 FT 선언 뒤에도 마지막 스냅샷은 지연 노출될 수 있으므로 공통 Factory의 5분 보존 정책을 따른다.
     * <p>
     * <b>호출하는 곳</b> — {@code AdminManualFeedController.finishFixture}({@code EventIngestService.onFullTime} 직후).
     *
     * @param fixtureId 종료를 선언한 내부 경기 ID
     */
    public void markFixtureClosing(long fixtureId) {
        botInputLifecycle.markFixtureClosing(fixtureId, clock.instant());
        log.info("Manual fixture marked closing: fixtureId={}", fixtureId);
    }

}
