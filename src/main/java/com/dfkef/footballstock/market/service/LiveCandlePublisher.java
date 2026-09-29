package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.dto.LiveCandleSnapshot;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 변경된 메모리 1분봉을 선수별 STOMP 채널로 최대 1초에 한 번 전송한다.
 * <p>
 * 목적지는 {@code /topic/players/{playerId}/candles}다. 봉마다 마지막으로 보낸 {@code version}을 기억해 바뀐 봉만 보낸다.
 * {@code publishedVersionMap}은 겹쳐 돌지 않는 {@code fixedDelay} 스케줄 메서드만 만지므로 일반 {@code HashMap}이다.
 */
@Service
@Slf4j
public class LiveCandlePublisher {

    private static final long PUBLISH_INTERVAL_MILLIS = 1_000L;
    private static final String DESTINATION_PREFIX = "/topic/players/";
    private static final String DESTINATION_SUFFIX = "/candles";

    private final LiveCandleAggregator liveCandleAggregator;
    private final SimpMessagingTemplate messagingTemplate;
    private final Map<CandleKey, Long> publishedVersionMap = new HashMap<>();

    /**
     * 메모리 봉 조회와 선수별 STOMP 전송에 필요한 의존성을 연결한다.
     *
     * @param liveCandleAggregator 커밋된 체결을 메모리 봉으로 집계하는 서비스
     * @param messagingTemplate STOMP 목적지로 메시지를 전송하는 Spring 템플릿
     */
    public LiveCandlePublisher(
            LiveCandleAggregator liveCandleAggregator,
            SimpMessagingTemplate messagingTemplate
    ) {
        this.liveCandleAggregator = liveCandleAggregator;
        this.messagingTemplate = messagingTemplate;
    }

    /**
     * 마지막 전송 뒤 version이 바뀐 봉만 해당 선수의 구독 채널로 전송한다.
     * 전송이 성공한 뒤 version을 기록하므로 전송 예외가 발생한 봉은 다음 실행에서 재시도된다.
     */
    @Scheduled(fixedDelay = PUBLISH_INTERVAL_MILLIS)
    void publishChangedCandles() {
        List<LiveCandleSnapshot> snapshotList = liveCandleAggregator.getAllSnapshots();
        Set<CandleKey> activeCandleKeySet = new HashSet<>();
        int publishedCandleCount = 0;

        // 각 봉의 마지막 전송 version과 현재 version을 비교해 변경본만 보낸다.
        for (LiveCandleSnapshot snapshot : snapshotList) {
            CandleKey candleKey = new CandleKey(snapshot.playerId(), snapshot.bucketStart());
            activeCandleKeySet.add(candleKey);
            Long publishedVersion = publishedVersionMap.get(candleKey);
            if (publishedVersion != null && publishedVersion == snapshot.version()) {
                continue;
            }

            String destination = DESTINATION_PREFIX + snapshot.playerId() + DESTINATION_SUFFIX;
            messagingTemplate.convertAndSend(destination, snapshot);
            publishedVersionMap.put(candleKey, snapshot.version());
            publishedCandleCount++;
        }

        // 집계기에서 보관 범위를 벗어난 봉의 전송 기록도 함께 제거한다.
        publishedVersionMap.keySet().retainAll(activeCandleKeySet);
        if (publishedCandleCount > 0) {
            log.debug("Live candles published. candleCount={}", publishedCandleCount);
        }
    }

    /** 선수와 1분 구간이 같은 봉의 마지막 전송 version을 구분하는 키. */
    private record CandleKey(long playerId, Instant bucketStart) {
    }
}
