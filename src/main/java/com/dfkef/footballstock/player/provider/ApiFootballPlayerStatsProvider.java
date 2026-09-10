package com.dfkef.footballstock.player.provider;

import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * API-Football 어댑터 (§3.3) — 무료 티어 {@code /players?id&season}.
 * <pre>{@code
 * GET https://v3.football.api-sports.io/players?id={playerId}&season={season}
 * 헤더: x-apisports-key
 * }</pre>
 * 응답의 {@code statistics[]}가 그 시즌 뛴 <b>대회마다</b> 한 항목씩 들어 있어
 * {@link SeasonCompetitionStats}와 1:1로 대응한다.
 * <p>
 * <b>실측으로 확인한 무료 티어 제약 (2026-07-17):</b>
 * <ul>
 *   <li>시즌 2022~2024만 열린다. 그 밖은 {@code "Free plans do not have access to
 *       this season"}으로 즉시 거부 — 하루 100콜 쿼터와는 별개의 축이다
 *   <li>일부 리그({@code league=292} K리그 등)는 <b>에러 없이 빈 응답</b>을 준다.
 *       평점이 없는 리그이므로 상장 대상에서 제외해야 한다 (§3.3)
 * </ul>
 * 자세한 내용은 {@code Markdown/Project/FootballStock/API-FOOTBALL-NOTES.md} 참조.
 * <p>
 * API 키는 환경변수로만 주입한다 — 소스·문서 어디에도 평문 커밋 금지.
 */
@Primary
@Component
@RequiredArgsConstructor
@Slf4j
public class ApiFootballPlayerStatsProvider implements PlayerSeasonStatsProvider {


    private final RestClient apiFootballRestClient;

    @Override
    public String providerKey() {
        return "API_FOOTBALL";
    }

    /**
     * {@code /players/seasons?player=}를 호출한다. 응답의 {@code response}가 정수 배열이라
     * 그대로 옮긴다.
     * <pre>{@code
     * GET https://v3.football.api-sports.io/players/seasons?player={playerId}
     * }</pre>
     */
    @Override
    public List<Integer> fetchSeasons(long externalPlayerId) {

        JsonNode responseBody = apiFootballRestClient.get()
                .uri("/players/seasons?player={player}", externalPlayerId)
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

        log.debug("API-Football player seasons received. externalPlayerId={}, seasonCount={}",
                externalPlayerId, responseBody.path("response").size());
        return responseBody.path("response").valueStream()
                .map(JsonNode::asInt)
                .toList();
    }

    /**
     * {@code RestClient}로 호출해 API 응답의 대회별 집계를 {@link SeasonCompetitionStats}로 매핑한다.
     * <p>
     * Provider는 다음 원시 정보만 보존한다.
     * <ol>
     *   <li>{@code team.id}와 {@code league.id}를 결과에 그대로 보존
     *   <li>{@code games.rating}(문자열 실수)을 × 1,000 정수로 환산
     *       — 출전 0이면 조각 제외, 출전 기록이 있는데 없으면 상장 실패
     *   <li>{@code cards.red} → {@code redCards}, {@code games.lineups} → {@code lineups}
     * </ol>
     * {@code league.id}의 유형 판정은 이 Provider가 아니라 상장 경로가
     * {@code competition_classification}에서 처리한다.
     * 시즌 윈도우 밖 요청은 호출 전에 거부해 쿼터를 아낀다.
     * 최종 경로에서는 분류되지 않은 대회를 조용히 제외하거나 1.0으로 넘기지 않고
     * 상장을 실패시킨다.
     */
    @Override
    public List<SeasonCompetitionStats> fetchSeasonStats(long externalPlayerId, int season) {

        JsonNode responseBody = apiFootballRestClient.get()
                .uri("/players?id={id}&season={season}", externalPlayerId, season)
                .retrieve()
                .onStatus(status -> !status.is2xxSuccessful(),
                        (request, response) -> {
                            throw new IllegalStateException(
                                    "API-Football request failed with status: " + response.getStatusCode());
                        })
                .body(JsonNode.class);

        if(responseBody == null || responseBody.isEmpty()) {
            throw new IllegalStateException("No response from API-FOOTBALL.");
        }

        if (!responseBody.path("errors").isEmpty()) {
            throw new IllegalStateException(
                    "API-Football returned errors: " + responseBody.path("errors"));
        }

        JsonNode statistics = responseBody
                .path("response")
                .path(0)
                .path("statistics");

        log.debug("API-Football player stats received. externalPlayerId={}, season={}, statCount={}",
                externalPlayerId, season, statistics.size());
        return statistics.valueStream()
                .filter(jsonNode -> jsonNode.path("games").path("appearences").asInt() > 0)
                .map(jsonNode -> {
                    long teamId = jsonNode.path("team").path("id").asLong();
                    long leagueId = jsonNode.path("league").path("id").asLong();
                    int appearances = jsonNode.path("games").path("appearences").asInt();
                    int lineups = jsonNode.path("games").path("lineups").asInt();
                    long goals = jsonNode.path("goals").path("total").asLong();
                    long assists = jsonNode.path("goals").path("assists").asLong();
                    JsonNode rating = jsonNode.path("games").path("rating");
                    Integer avgRatingMilli = null;

                    if (!rating.isMissingNode() && !rating.isNull() && !rating.asText().isBlank()) {
                        try {
                            avgRatingMilli = Math.toIntExact(
                                    Math.round(Double.parseDouble(rating.asText()) * 1_000));
                        } catch (NumberFormatException exception) {
                            throw new IllegalStateException(
                                    "API-Football rating is invalid. leagueId=" + leagueId, exception);
                        }
                    }
                    int redCards = jsonNode.path("cards").path("red").asInt() +
                            jsonNode.path("cards").path("yellowred").asInt();
                    int minutes = jsonNode.path("games").path("minutes").asInt();

                    return new SeasonCompetitionStats(
                            teamId, leagueId,
                            appearances, lineups, goals, assists, avgRatingMilli, redCards, minutes);
                })
                .toList();
    }
}
