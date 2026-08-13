package com.dfkef.footballstock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * {@code @EnableScheduling}은 리플레이 재생 틱이 첫 소비자다 ({@code ReplayProvider}).
 * 이후 {@code BotEngine} 순회(§7.2)와 {@code DailyAssetSnapshotService} 마감 배치(D18)도
 * 같은 관리형 풀을 쓴다 — 스레드를 직접 만드는 코드는 §6.3 동시성 테스트 말고는 두지 않는다.
 */
@SpringBootApplication
@EnableScheduling
public class FootballstockApplication {

	public static void main(String[] args) {
		SpringApplication.run(FootballstockApplication.class, args);
	}

}
