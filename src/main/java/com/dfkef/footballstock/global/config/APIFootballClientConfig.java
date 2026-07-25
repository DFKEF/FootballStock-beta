package com.dfkef.footballstock.global.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class APIFootballClientConfig {
    @Bean
    RestClient apiFootballRestClient(
            RestClient.Builder builder,
            @Value("${api-football.base-url}") String baseUrl,
            @Value("${api-football.key}") String apiKey
    ) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "API_FOOTBALL_KEY가 설정되지 않았습니다."
            );
        }

        return builder
                .baseUrl(baseUrl)
                .defaultHeader("x-apisports-key", apiKey)
                .build();
    }
}
