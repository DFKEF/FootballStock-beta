package com.dfkef.footballstock.global.config;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 모든 시간 접근은 해당 Clock bean 경유. {@code Instant.now()} 직접 호출 금지.<br>
 * 테스트에서 {@code Clock.fixed(...)}로 교체해 정정 유예({@code D23})·봇 지연({@code D31})·TTL을 밀리초에 검증한다.
 */
@Configuration
public class ClockConfig {

    /**
     * 시스템 기본 시간대의 벽시계.
     *
     * @return 애플리케이션 전역에서 주입해 쓸 {@link Clock} 빈
     */
    @Bean
    public Clock clock() {
//        return Clock.fixed(Instant.parse("2025-08-15T00:00:00Z"), ZoneOffset.UTC);
        return Clock.systemDefaultZone();
    }
}
