package com.dfkef.footballstock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * FootballStock 스프링 부트 진입점.
 * <p>
 * <b>{@code @EnableScheduling}이 켜는 것</b> — 아래 {@code @Scheduled} 메서드는 Java 코드 어디에서도 직접 부르지 않는다.
 * 이 설정 덕분에 Spring이 시간에 맞춰 호출한다.
 * <ul>
 *   <li>봇: {@code BotEngine.tick}(5초), {@code BotOrderCleanupScheduler}(10초)
 *   <li>경기: {@code ReplayProvider.tick}(1초), {@code LiveEventPollingScheduler.pollLiveFixtures}(설정한 주기),
 *       {@code APIbasedSyncService}(매일 UTC 00:00 일정 동기화, 실패분 30분 뒤 재시도),
 *       {@code FixtureSettlementScheduler}(1분마다 정산 대상 확인)
 *   <li>시세·자산: {@code LiveCandlePublisher}(1초), {@code CandleAggregator}(매분 봉 확정·UTC 00:00 작업),
 *       {@code DailyAssetSnapshotService}(UTC 00:00 하루 마감 총자산)
 * </ul>
 * 모두 {@code TaskSchedulerConfig}의 관리형 스레드 풀에서 돈다. 스레드를 직접 만드는 운영 코드는 두지 않는다.
 */
@SpringBootApplication
@EnableScheduling
public class FootballstockApplication {

	public static void main(String[] args) {
		SpringApplication.run(FootballstockApplication.class, args);
	}

}
