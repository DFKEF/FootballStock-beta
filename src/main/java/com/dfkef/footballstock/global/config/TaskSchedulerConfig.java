package com.dfkef.footballstock.global.config;

import org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * <h2>애플리케이션의 일반 예약 작업이 사용할 스케줄러를 등록한다.</h2>
 *
 * <p>WebSocket 메시지 브로커가 내부 스케줄러를 먼저 등록하면 Spring Boot는
 * 일반 {@code taskScheduler}가 이미 있다고 판단해 자동 생성을 건너뛴다.<br>
 * 경기 사전 확인과 {@code @Scheduled} 작업이 사용할 Bean을 별도로 명시한다.</p>
 *
 * <p><b>이 스케줄러를 쓰는 곳</b> — 모든 {@code @Scheduled} 메서드(목록은 {@code FootballstockApplication} 설명)와
 * {@code FixturePreflightScheduler}의 킥오프 30분 전 단발 예약.</p>
 */
@Configuration
public class TaskSchedulerConfig {

    /**
     * <h4>Spring Boot의 스케줄링 설정을 적용한 일반 작업 스케줄러를 만든다.</h4>
     *
     * <p>Bean 이름은 메서드 이름을 따라 {@code taskScheduler}가 된다.<br>
     * {@code FixturePreflightScheduler}의 같은 이름 한정자가 이 Bean을 주입받는다.</p>
     *
     * @param builder {@code spring.task.scheduling} 설정이 적용된 생성 도구
     * @return 경기 사전 확인과 반복 예약 작업이 공유할 스케줄러
     */
    @Bean
    public ThreadPoolTaskScheduler taskScheduler(
            ThreadPoolTaskSchedulerBuilder builder
    ) {
        return builder.build();
    }
}
