package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.player.domain.MatchSide;
import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/** API-Football {@code /fixtures/players} 선수 스탯 어댑터. */
@Component
@RequiredArgsConstructor
public class ApiFootballMatchStatProvider implements MatchStatProvider {

    private final RestClient apiFootballRestClient;

    @Override
    public String providerKey() {
        return "API_FOOTBALL";
    }

    /**
     * 경기 하나의 현재 선수별 팀·평점을 조회한다.
     * 라이브 결과는 저장하지 않고 호출부가 봇용 인메모리 평점 맵에 공급한다.
     */
    public List<StatLine> fetchLiveStats(Fixture fixture) {
        // 등록된 경기의 외부 번호로 현재 선수별 스탯을 조회한다.
        JsonNode responseBody = apiFootballRestClient.get()
                .uri("/fixtures/players?fixture={fixture}", fixture.getExternalFixtureId())
                .retrieve()
                .onStatus(status -> !status.is2xxSuccessful(),
                        (request, response) -> {
                            throw new IllegalStateException(
                                    "API-Football request failed with status: " + response.getStatusCode());
                        })
                .body(JsonNode.class);

        validateResponse(responseBody);

        // 홈·원정 팀 블록을 선수별 표준 StatLine 하나로 평탄화한다.
        return responseBody.path("response").valueStream()
                .flatMap(teamItem -> normalizeTeam(teamItem, fixture))
                .toList();
    }

    private Stream<StatLine> normalizeTeam(JsonNode teamItem, Fixture fixture) {
        // 응답 팀을 내부 경기의 홈·원정 중 어느 쪽인지 먼저 확정한다.
        JsonNode team = teamItem.path("team");
        long externalTeamId = requiredLong(team, "id");
        String teamName = requiredText(team, "name");
        MatchSide teamSide = resolveTeamSide(fixture, teamName);

        // 같은 팀의 선수 행에 팀 번호와 확정된 홈·원정 방향을 함께 붙인다.
        return teamItem.path("players").valueStream()
                .map(playerItem -> {
                    JsonNode player = playerItem.path("player");
                    JsonNode statistics = playerItem.path("statistics").path(0);
                    return new StatLine(
                            requiredLong(player, "id"),
                            externalTeamId,
                            statistics.path("games").path("minutes").asInt(),
                            statistics.path("goals").path("total").asInt(),
                            statistics.path("goals").path("assists").asInt(),
                            parseRatingMilli(statistics.path("games").path("rating")),
                            statistics.path("cards").path("red").asInt(),
                            teamSide
                    );
                });
    }

    private MatchSide resolveTeamSide(Fixture fixture, String teamName) {
        if (fixture.getHomeTeam().equals(teamName)) {
            return MatchSide.HOME;
        }
        if (fixture.getAwayTeam().equals(teamName)) {
            return MatchSide.AWAY;
        }
        throw new IllegalStateException(
                "API-Football team does not match fixture. fixtureId=" + fixture.getId()
                        + ", team=" + teamName);
    }

    private Integer parseRatingMilli(JsonNode ratingNode) {
        // 라이브 중 아직 산출되지 않은 평점은 null로 보존한다.
        if (ratingNode.isMissingNode() || ratingNode.isNull() || ratingNode.asString().isBlank()) {
            return null;
        }

        // API 소수 평점을 프로젝트의 ×1,000 정수 단위로 정확히 변환한다.
        try {
            return new BigDecimal(ratingNode.asString()).movePointRight(3).intValueExact();
        } catch (NumberFormatException | ArithmeticException exception) {
            throw new IllegalStateException(
                    "Invalid API-Football rating: " + ratingNode.asString(), exception);
        }
    }

    private void validateResponse(JsonNode responseBody) {
        if (responseBody == null || responseBody.isEmpty()) {
            throw new IllegalStateException("No response from API-FOOTBALL.");
        }
        if (!responseBody.path("errors").isEmpty()) {
            throw new IllegalStateException(
                    "API-Football returned errors: " + responseBody.path("errors"));
        }
    }

    private long requiredLong(JsonNode node, String fieldName) {
        JsonNode value = node.path(fieldName);
        if (!value.isNumber() || value.asLong() <= 0) {
            throw new IllegalStateException("API-Football field is missing: " + fieldName);
        }
        return value.asLong();
    }

    private String requiredText(JsonNode node, String fieldName) {
        String value = node.path(fieldName).asString();
        if (value.isBlank()) {
            throw new IllegalStateException("API-Football field is missing: " + fieldName);
        }
        return value;
    }
}
