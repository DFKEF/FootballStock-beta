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
 * <p>
 * <b>호출하는 곳</b> — {@code AdminPlayerController}가 이 구현체를 {@code ListingService.listPlayer}에 넘기고,
 * 상장 계산이 {@link #fetchSeasons}로 시즌을 고른 뒤 {@link #fetchSeasonStats}를 시즌마다 부른다.
 * 같은 인터페이스를 구현한 수동 상장용 provider가 있어 {@code @Primary}로 기본 구현을 정한다.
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
     * {@code /players?id&season}을 호출해 응답의 대회별 집계를 {@link SeasonCompetitionStats}로 매핑한다.
     * <p>
     * Provider는 다음 원시 정보만 보존한다.
     * <ol>
     *   <li>{@code team.id}와 {@code league.id}를 결과에 그대로 보존
     *   <li>출전 수({@code games.appearences}, API 원문 철자)가 0이어도 팀·대회 문맥은 남기고, 팀 ID가 0인 조각만 뺀다
     *   <li>{@code games.rating}(문자열 실수)을 × 1,000 정수로 환산 — 없으면 {@code null}을 그대로 담는다
     *   <li>퇴장 수 = {@code cards.red + cards.yellowred}, 선발 수 = {@code games.lineups}
     * </ol>
     * {@code league.id}의 유형 판정과 "출전했는데 평점이 없음" 실패 판정은 이 Provider가 아니라 상장 경로({@code ListingService})가 한다.
     * 시간 결측과 0분을 구분하며, 미분류 대회 제외와 결측 평점의 관리자 검토는 상장 경로가 처리한다.
     *
     * @param externalPlayerId API-Football {@code player.id}
     * @param season 시즌 시작 연도
     * @return 무출전 문맥을 포함한 대회별 시즌 집계 목록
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
                // 팀 정보가 없는 조각은 제외해 상장 검사에서 /teams?id=0을 호출하지 않는다.
                .filter(jsonNode -> jsonNode.path("team").path("id").asLong() != 0L)
                .map(jsonNode -> {
                    // 한 시즌에 이적했다면 같은 대회라도 팀별로 조각이 따로 온다.
                    long teamId = jsonNode.path("team").path("id").asLong();
                    long leagueId = jsonNode.path("league").path("id").asLong();

                    // 출전 수는 0도 정상 값이다. 숫자가 아니거나 int 범위를 벗어나면 실패한다.
                    JsonNode appearanceCount = jsonNode.path("games").path("appearences");
                    if (!appearanceCount.isIntegralNumber()
                            || appearanceCount.asLong() < 0
                            || appearanceCount.asLong() > Integer.MAX_VALUE) {
                        throw new IllegalStateException("API-Football appearance count is missing or invalid. leagueId=" + leagueId);
                    }
                    int appearances = appearanceCount.asInt();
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

                    // 출전 시간이 비어 있으면 0이 아니라 null로 남겨 명시적 0분과 구분한다.
                    JsonNode playingMinutes = jsonNode.path("games").path("minutes");
                    Integer minutes = playingMinutes.isMissingNode() || playingMinutes.isNull()
                            ? null
                            : playingMinutes.asInt();

                    return new SeasonCompetitionStats(
                            teamId, leagueId,
                            appearances, lineups, goals, assists, avgRatingMilli, redCards, minutes);
                })
                .toList();
    }
}
