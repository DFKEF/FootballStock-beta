package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import com.dfkef.footballstock.market.dto.LiveCandleSnapshot;
import com.dfkef.footballstock.market.event.TradeExecutedEvent;

/** {@code LiveCandlePublisher}가 변경된 메모리 봉만 전송하는 계약을 검증한다. */
class LiveCandlePublisherTest {

    private static final long PLAYER_ID = 1L;
    private static final String PUBLISHER_CLASS_NAME =
            "com.dfkef.footballstock.market.service.LiveCandlePublisher";
    private static final String DESTINATION = "/topic/players/1/candles";

    @Test
    @DisplayName("같은 version은 다시 보내지 않고 변경된 봉만 선수별 채널로 전송한다")
    void publishesOnlyCandlesWhoseVersionChanged() throws ReflectiveOperationException {
        LiveCandleAggregator aggregator = new LiveCandleAggregator();
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        Object publisher = createPublisher(aggregator, messagingTemplate);

        aggregator.aggregate(trade(1_000L, "2026-07-22T10:05:10Z"));
        aggregator.aggregate(trade(1_100L, "2026-07-22T10:06:10Z"));
        publish(publisher);
        verify(messagingTemplate, times(2)).convertAndSend(eq(DESTINATION),
                org.mockito.ArgumentMatchers.any(LiveCandleSnapshot.class));

        clearInvocations(messagingTemplate);
        publish(publisher);
        verifyNoInteractions(messagingTemplate);

        aggregator.aggregate(trade(1_050L, "2026-07-22T10:05:30Z"));
        publish(publisher);

        ArgumentCaptor<LiveCandleSnapshot> snapshotCaptor =
                ArgumentCaptor.forClass(LiveCandleSnapshot.class);
        verify(messagingTemplate).convertAndSend(eq(DESTINATION), snapshotCaptor.capture());
        LiveCandleSnapshot sentSnapshot = snapshotCaptor.getValue();
        assertEquals(Instant.parse("2026-07-22T10:05:00Z"), sentSnapshot.bucketStart());
        assertEquals(2L, sentSnapshot.version());
    }

    private Object createPublisher(
            LiveCandleAggregator aggregator,
            SimpMessagingTemplate messagingTemplate
    ) throws ReflectiveOperationException {
        Class<?> publisherClass = Class.forName(PUBLISHER_CLASS_NAME);
        Constructor<?> constructor = Arrays.stream(publisherClass.getDeclaredConstructors())
                .filter(candidate -> Arrays.equals(
                        candidate.getParameterTypes(),
                        new Class<?>[]{LiveCandleAggregator.class, SimpMessagingTemplate.class}))
                .findFirst()
                .orElseThrow(() -> new NoSuchMethodException(
                        "LiveCandleAggregator와 SimpMessagingTemplate을 받는 생성자가 필요합니다."));
        constructor.setAccessible(true);
        return constructor.newInstance(aggregator, messagingTemplate);
    }

    private void publish(Object publisher) throws ReflectiveOperationException {
        try {
            Method publishMethod = publisher.getClass().getDeclaredMethod("publishChangedCandles");
            publishMethod.setAccessible(true);
            publishMethod.invoke(publisher);
        } catch (InvocationTargetException exception) {
            throw new AssertionError("LiveCandlePublisher 전송 중 예외가 발생했습니다.",
                    exception.getTargetException());
        }
    }

    private TradeExecutedEvent trade(long price, String executedAt) {
        return new TradeExecutedEvent(PLAYER_ID, price, 1L, Instant.parse(executedAt));
    }
}
