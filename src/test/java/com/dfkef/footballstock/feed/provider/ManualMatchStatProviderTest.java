package com.dfkef.footballstock.feed.provider;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
import com.dfkef.footballstock.feed.provider.dto.ManualStatSnapshot;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.feed.service.StatIngestService;
import com.dfkef.footballstock.player.domain.MatchSide;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import tools.jackson.databind.ObjectMapper;

class ManualMatchStatProviderTest {

    @Test
    @DisplayName("수기 JSON의 스냅샷 ID와 평점을 저장 후 봇에게 그대로 전달한다")
    void forwardsExplicitSnapshotIdsFromManualJson() {
        Instant now = Instant.parse("2026-09-12T00:00:00Z");
        StatIngestService statIngestService = mock(StatIngestService.class);
        BotInputLifecycle botInputLifecycle = mock(BotInputLifecycle.class);
        ManualMatchStatProvider provider = new ManualMatchStatProvider(
                statIngestService, botInputLifecycle, Clock.fixed(now, ZoneOffset.UTC));
        ObjectMapper objectMapper = new ObjectMapper();
        org.junit.jupiter.api.Assertions.assertEquals("MANUAL", provider.providerKey());

        // 수기에서도 0분·0점은 팀 문맥만 공급하고, 출전한 0점은 유효 평점으로 공급한다.
        List<StatLine> zeroStats = List.of(
                new StatLine(277L, 50L, 0, 0, 0, 0, 0, MatchSide.HOME),
                new StatLine(278L, 50L, 12, 0, 0, 0, 0, MatchSide.HOME));
        provider.submitStats(900L, new ManualStatSnapshot("manual-zero", zeroStats));
        org.mockito.Mockito.verify(statIngestService).ingest(900L, zeroStats);
        org.mockito.Mockito.verify(botInputLifecycle).updateRating(900L, 277L, 50L, null, "manual-zero", now);
        org.mockito.Mockito.verify(botInputLifecycle).updateRating(900L, 278L, 50L, 0, "manual-zero", now);

        for (int index = 1; index <= 2; index++) {
            ManualStatSnapshot snapshot = objectMapper.readValue("""
                    {"ratingSnapshotId":"manual-%d","statLineList":[{
                      "externalPlayerId":276,"externalTeamId":50,"minutes":30,
                      "goals":1,"assists":0,"ratingMilli":7350,"redCards":0,"teamSide":"HOME"
                    }]}
                    """.formatted(index), ManualStatSnapshot.class);
            provider.submitStats(900L, snapshot);
        }

        List<StatLine> stats = List.of(new StatLine(276L, 50L, 30, 1, 0, 7_350, 0, MatchSide.HOME));
        InOrder order = inOrder(statIngestService, botInputLifecycle);
        order.verify(statIngestService).ingest(900L, stats);
        order.verify(botInputLifecycle).updateRating(900L, 276L, 50L, 7_350, "manual-1", now);
        order.verify(statIngestService).ingest(900L, stats);
        order.verify(botInputLifecycle).updateRating(900L, 276L, 50L, 7_350, "manual-2", now);
    }
}
