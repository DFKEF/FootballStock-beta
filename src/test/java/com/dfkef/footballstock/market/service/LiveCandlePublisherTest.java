package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import com.dfkef.footballstock.market.dto.LiveCandleSnapshot;
import com.dfkef.footballstock.market.event.TradeExecutedEvent;

/** {@code LiveCandlePublisher}가 변경된 메모리 봉만 전송하는 계약을 검증한다. */
class LiveCandlePublisherTest {

    private static final long PLAYER_ID = 1L;
    private static final String DESTINATION = "/topic/players/1/candles";

    @Test
    @DisplayName("같은 version은 다시 보내지 않고 변경된 봉만 선수별 채널로 전송한다")
    void publishesOnlyCandlesWhoseVersionChanged() {
        LiveCandleAggregator aggregator = new LiveCandleAggregator();
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        LiveCandlePublisher publisher = new LiveCandlePublisher(aggregator, messagingTemplate);

        aggregator.aggregate(trade(1_000L, "2026-07-22T10:05:10Z"));
        aggregator.aggregate(trade(1_100L, "2026-07-22T10:06:10Z"));
        publisher.publishChangedCandles();
        verify(messagingTemplate, times(2)).convertAndSend(eq(DESTINATION),
                org.mockito.ArgumentMatchers.any(LiveCandleSnapshot.class));

        clearInvocations(messagingTemplate);
        publisher.publishChangedCandles();
        verifyNoInteractions(messagingTemplate);

        aggregator.aggregate(trade(1_050L, "2026-07-22T10:05:30Z"));
        publisher.publishChangedCandles();

        ArgumentCaptor<LiveCandleSnapshot> snapshotCaptor =
                ArgumentCaptor.forClass(LiveCandleSnapshot.class);
        verify(messagingTemplate).convertAndSend(eq(DESTINATION), snapshotCaptor.capture());
        LiveCandleSnapshot sentSnapshot = snapshotCaptor.getValue();
        assertEquals(Instant.parse("2026-07-22T10:05:00Z"), sentSnapshot.bucketStart());
        assertEquals(2L, sentSnapshot.version());
    }

    private TradeExecutedEvent trade(long price, String executedAt) {
        return new TradeExecutedEvent(PLAYER_ID, price, 1L, Instant.parse(executedAt));
    }
}
