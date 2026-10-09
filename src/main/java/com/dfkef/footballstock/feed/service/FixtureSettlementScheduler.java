package com.dfkef.footballstock.feed.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 정정 유예가 만료된 경기를 주기적으로 정산한다.
 * <p>
 * 스레드를 직접 만들지 않고 Spring의 관리형 풀을 쓴다 (§7.2). 경기 하나가 실패해도
 * 나머지 경기는 계속 정산해야 하므로 여기서 잡고, 실패한 경기는 {@code FINISHED}로
 * 남아 다음 틱에 다시 시도된다.
 * <p>
 * 정산 전에 {@link FixtureSettlementService#finalCheck}로 API-Football 경기의 스탯·이벤트를
 * 한 번 더 받는다. 마지막 확인이 안 된 경기는 5분 뒤 틱부터 다시 본다.
 * <p>
 * <b>흐름(1분마다)</b> — {@code findDueFixtureIds}(유예가 지난 {@code FINISHED}) → 5분 재시도 대기 중인 경기 제외
 * → {@code finalCheck} → 통과한 경기만 {@code settleFixture}(경기마다 트랜잭션 하나).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FixtureSettlementScheduler {

    /** 정산 확인 주기(ms). 유예가 하루라 분 단위 확인으로 충분하다. */
    private static final long TICK_MILLIS = 60_000L;

    /** 마지막 확인에 실패한 경기를 다시 보기까지의 간격. 1분마다 API를 부르지 않기 위해서다. */
    private static final Duration FINAL_CHECK_RETRY_DELAY = Duration.ofMinutes(5);

    private final FixtureSettlementService fixtureSettlementService;
    private final Clock clock;

    /*
        마지막 확인에 실패한 경기의 다음 시도 시각.
        fixedDelay라 틱이 겹치지 않으므로 동기화하지 않는다. 재기동하면 비워지지만 5분만 앞당겨질 뿐이다.
     */
    private final Map<Long, Instant> finalCheckRetryAtMap = new HashMap<>();

    /**
     * 정정 유예가 끝난 {@code FINISHED} 경기를 찾아 마지막 확인 뒤 순서대로 배당 정산한다.
     * <p>
     * {@code fixedDelay = 60_000}은 이전 회차가 <b>끝난 뒤 1분 후</b> 다음 회차를
     * 시작한다는 뜻이다. 경기 하나가 실패하면 로그를 남기고 다음 경기를 계속 처리한다.
     * 실패한 경기는 {@code FINISHED}로 남아 다음 회차에 다시 조회된다.
     */
    @Scheduled(fixedDelay = TICK_MILLIS)
    public void tick() {
        Instant now = clock.instant();

        // 유예가 끝난 경기 중 5분 안에 마지막 확인에 실패한 경기는 이번 틱에서 뺀다.
        List<Long> dueFixtureIdList = fixtureSettlementService.findDueFixtureIds().stream()
                .filter(fixtureId -> {
                    Instant retryAt = finalCheckRetryAtMap.get(fixtureId);
                    return retryAt == null || !retryAt.isAfter(now);
                })
                .toList();
        if (dueFixtureIdList.isEmpty()) {
            return;
        }

        // 마지막 확인을 통과한 경기만 정산한다.
        Set<Long> settleableFixtureIdSet = fixtureSettlementService.finalCheck(dueFixtureIdList);

        dueFixtureIdList.forEach(fixtureId -> {
            if (!settleableFixtureIdSet.contains(fixtureId)) {
                finalCheckRetryAtMap.put(fixtureId, now.plus(FINAL_CHECK_RETRY_DELAY));
                return;
            }
            finalCheckRetryAtMap.remove(fixtureId);
            try {
                fixtureSettlementService.settleFixture(fixtureId);
            } catch (RuntimeException exception) {
                /*
                    스탯 라인 누락 등으로 실패하면 FINISHED로 남아 다시 시도된다.
                    다음 틱마다 마지막 확인이 API를 부르지 않도록 이 경기도 5분 뒤로 미룬다.
                    반복 실패 경기는 관리자가 SETTLEMENT_HELD로 바꿔 자동 재시도를 멈출 수 있다.
                 */
                finalCheckRetryAtMap.put(fixtureId, now.plus(FINAL_CHECK_RETRY_DELAY));
                log.warn("Fixture settlement failed. fixtureId={}", fixtureId, exception);
            }
        });
    }
}
