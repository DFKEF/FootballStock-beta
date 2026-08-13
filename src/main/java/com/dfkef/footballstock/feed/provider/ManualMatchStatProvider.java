package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.bot.engine.BotContextFactory;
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
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ManualMatchStatProvider implements MatchStatProvider {

    private final StatIngestService statIngestService;
    private final BotContextFactory botContextFactory;
    private final Clock clock;

    @Override
    public String providerKey() {
        return "MANUAL";
    }

    /**
     * 관리자가 입력한 경기 하나의 스탯 라인을 수신한다.
     * <p>
     * 결장자까지 포함한 그 경기 전원을 한 번에 받는다 — 일부만 보내면 빠진 선수의 행이
     * 남지 않아 배당에서 통째로 빠진다 (D26 — 결장은 0점으로 포함).
     * 재수집도 이 경로로 다시 보내면 같은 행이 최종본으로 덮인다.
     *
     * @param fixtureId    대상 경기 ID (내부 ID)
     * @param statLineList 관리자가 입력한 선수별 스탯 라인
     */
    public void submitStats(long fixtureId, List<StatLine> statLineList) {
        // 경기 전체 스탯이 비어 있으면 결장자를 포함한 최종 행을 만들 수 없으므로 거절한다.
        if (statLineList == null || statLineList.isEmpty()) {
            throw new IllegalArgumentException("statLineList is required for manual stats");
        }

        // 관리자가 보낸 경기 스탯을 배당 계산용 최종 입력으로 먼저 저장한다.
        statIngestService.ingest(fixtureId, statLineList);

        // 수기 입력 시점의 팀과 평점을 봇용 라이브 스냅샷에도 공급한다.
        Instant receivedAt = clock.instant();
        statLineList.forEach(statLine -> botContextFactory.updateRating(
                fixtureId,
                statLine.externalPlayerId(),
                statLine.externalTeamId(),
                statLine.ratingMilli(),
                receivedAt
        ));
    }
}
