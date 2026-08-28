package com.dfkef.footballstock.feed.service;

import java.util.List;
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
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FixtureSettlementScheduler {

    /** 정산 확인 주기(ms). 유예가 30분이라 분 단위 확인으로 충분하다. */
    private static final long TICK_MILLIS = 60_000L;

    private final FixtureSettlementService fixtureSettlementService;

    @Scheduled(fixedDelay = TICK_MILLIS)
    public void tick() {

        List<Long> dueFixtureIdList = fixtureSettlementService.findDueFixtureIds();

        dueFixtureIdList.forEach(fixtureId -> {
            try {
                fixtureSettlementService.settleFixture(fixtureId);
            } catch (RuntimeException exception) {
                // 스탯 라인 누락 등으로 실패하면 FINISHED로 남아 다음 틱에 재시도된다.
                // 반복 실패 경기는 관리자가 SETTLEMENT_HELD로 바꿔 자동 재시도를 멈출 수 있다.
                log.warn("Fixture settlement failed. fixtureId={}", fixtureId, exception);
            }
        });
    }
}
