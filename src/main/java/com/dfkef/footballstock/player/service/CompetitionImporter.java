package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.player.domain.Competition;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/** API-Football 대회 카탈로그를 {@code competition} 테이블에 저장한다. */
@Component
@RequiredArgsConstructor
@Slf4j
public class CompetitionImporter {

    private final RestClient apiFootballRestClient;
    private final CompetitionRepository competitionRepository;

    /**
     * {@code GET /leagues} 응답의 대회 ID·국가명·대회명만 가져와 저장한다.
     * 기존 ID가 다시 오면 {@link CompetitionRepository#saveAll(Iterable)}이 최신 이름으로 갱신한다.
     *
     * @return 저장을 요청한 대회 수
     */
    public int importCompetitions() {
        JsonNode responseBody = apiFootballRestClient.get()
                .uri("/leagues")
                .retrieve()
                .onStatus(status -> !status.is2xxSuccessful(),
                        (request, response) -> {
                            throw new IllegalStateException(
                                    "API-Football request failed with status: " + response.getStatusCode());
                        })
                .body(JsonNode.class);

        if (responseBody == null || responseBody.isEmpty()) {
            throw new IllegalStateException("No response from API-FOOTBALL.");
        }

        if (!responseBody.path("errors").isEmpty()) {
            throw new IllegalStateException(
                    "API-Football returned errors: " + responseBody.path("errors"));
        }

        JsonNode response = responseBody.path("response");
        if (!response.isArray() || response.isEmpty()) {
            throw new IllegalStateException("API-Football returned no competitions.");
        }

        List<Competition> competitions = response.values().parallelStream()
                .map(this::toCompetition)
                .toList();

        competitionRepository.saveAll(competitions);
        log.info("Competition import completed. competitionCount={}", competitions.size());
        return competitions.size();
    }

    private Competition toCompetition(JsonNode item) {
        long leagueId = item.path("league").path("id").asLong();
        String countryName = item.path("country").path("name").asString();
        String leagueName = item.path("league").path("name").asString();

        if (leagueId <= 0 || countryName.isBlank() || leagueName.isBlank()) {
            throw new IllegalStateException(
                    "API-Football competition contains missing required fields: " + item);
        }

        return Competition.builder()
                .apiFootballLeagueId(leagueId)
                .countryName(countryName)
                .name(leagueName)
                .build();
    }
}
