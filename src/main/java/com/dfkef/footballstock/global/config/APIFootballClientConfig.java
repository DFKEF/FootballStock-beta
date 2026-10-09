package com.dfkef.footballstock.global.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * API-Football 기본 주소와 인증 헤더를 공통 {@link RestClient}에 설정한다.
 * <p>
 * API 키가 없으면 외부 호출 시점까지 오류를 미루지 않고 서버 기동을 실패시킨다.
 * <p>
 * <b>쓰는 곳</b> — 이 Bean({@code apiFootballRestClient})을 주입받아 API-Football을 호출하는 provider들.
 * Bean이 조건부가 아니어서 API-Football을 쓰지 않는 흐름(리플레이만 돌리기 등)도 키가 있어야 서버가 뜬다.
 */
@Configuration
public class APIFootballClientConfig {
    /**
     * 모든 API-Football provider가 공유할 HTTP 클라이언트를 만든다.
     *
     * @param baseUrl API-Football 기본 주소
     * @param apiKey {@code x-apisports-key} 헤더에 넣을 인증 키
     * @return 기본 주소와 인증 헤더가 설정된 클라이언트
     */
    @Bean
    RestClient apiFootballRestClient(
            @Value("${api-football.base-url}") String baseUrl,
            @Value("${api-football.key}") String apiKey
    ) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "API_FOOTBALL_KEY가 설정되지 않았습니다."
            );
        }

        RestClient.Builder builder = RestClient.builder();

        return builder
                .baseUrl(baseUrl)
                .defaultHeader("x-apisports-key", apiKey)
                .build();
    }
}
