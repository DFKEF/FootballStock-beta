package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.player.domain.MatchSide;
import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * API-Football {@code /fixtures} 응답의 선수 스탯 변환기.
 * <p>
 * 외부 API를 직접 부르지 않고, {@code ApiFootballFixtureProvider}가 받아 둔 {@code players} 배열만 {@link StatLine}으로 바꾼다.
 * <b>호출하는 곳</b> — {@code LiveEventPollingScheduler.pollStats}(LIVE는 봇 평점, FT는 배당 입력 저장까지),
 * {@code FixtureSettlementService.finalCheckFixture}(정산 직전 최종 스탯).
 */
@Component
@Slf4j
public class ApiFootballMatchStatProvider implements MatchStatProvider {

    @Override
    public String providerKey() {
        return "API_FOOTBALL";
    }

    /**
     * 경기 하나의 선수 스탯 배열을 표준 {@link StatLine} 목록으로 변환한다.
     * 저장과 봇 평점 반영은 호출부가 같은 목록으로 처리한다.
     *
     * @param fixture 내부 경기
     * @param playerStatListNode {@code /fixtures} 응답 한 건의 {@code players} 배열
     * @return 홈·원정 방향과 평점을 붙인 선수별 표준 스탯 목록
     */
    public List<StatLine> normalize(Fixture fixture, JsonNode playerStatListNode) {
        // 홈·원정 팀 블록을 선수별 표준 StatLine 하나로 평탄화한다.
        List<StatLine> statLineList = playerStatListNode.valueStream()
                .flatMap(teamItem -> normalizeTeam(teamItem, fixture))
                .toList();
        log.debug("API-Football live stats received. fixtureId={}, statCount={}",
                fixture.getId(), statLineList.size());
        return statLineList;
    }

    /*
        PRIVATE
     */

    /**
     * 홈 또는 원정 팀 블록 하나를 선수별 표준 스탯 행으로 펼친다.
     * <p>
     * 팀 방향은 팀 이름이 아니라 변하지 않는 외부 팀 번호로 판정한다.
     *
     * @param teamItem {@code /fixtures} 응답의 팀별 선수 스탯 블록
     * @param fixture 홈·원정 외부 팀 번호를 가진 내부 경기
     * @return 해당 팀 선수들의 표준 스탯 Stream
     */
    private Stream<StatLine> normalizeTeam(JsonNode teamItem, Fixture fixture) {
        // 응답 팀을 내부 경기의 홈·원정 중 어느 쪽인지 먼저 확정한다.
        JsonNode team = teamItem.path("team");
        long externalTeamId = requiredLong(team, "id", 1L);
        MatchSide teamSide = resolveTeamSide(fixture, externalTeamId);

        // 같은 팀의 선수 행에 팀 번호와 확정된 홈·원정 방향을 함께 붙인다.
        return teamItem.path("players").valueStream()
                .map(playerItem -> {
                    JsonNode player = playerItem.path("player");
                    JsonNode statistics = playerItem.path("statistics").path(0);
                    return new StatLine(
                            requiredLong(player, "id", 0L),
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

    /**
     * 외부 팀 번호가 현재 경기의 홈·원정 중 어느 쪽인지 확정하고, 불일치하면 실패시킨다.
     *
     * @param fixture 홈·원정 외부 팀 번호를 가진 내부 경기
     * @param externalTeamId API 선수 스탯 블록의 팀 번호
     * @return 내부 홈·원정 방향
     */
    private MatchSide resolveTeamSide(Fixture fixture, long externalTeamId) {
        if (Long.valueOf(externalTeamId).equals(fixture.getHomeExternalTeamId())) {
            return MatchSide.HOME;
        }
        if (Long.valueOf(externalTeamId).equals(fixture.getAwayExternalTeamId())) {
            return MatchSide.AWAY;
        }
        throw new IllegalStateException(
                "API-Football team does not match fixture. fixtureId=" + fixture.getId()
                        + ", externalTeamId=" + externalTeamId);
    }

    /**
     * API의 소수 평점을 프로젝트 표준인 1,000배 정수로 바꾼다.
     * <p>
     * 아직 평점이 없는 라이브 행은 {@code null}로 유지하고, 잘못된 숫자는 실패시킨다.
     *
     * @param ratingNode API의 선수 평점 값
     * @return 1,000배 정수 평점 또는 아직 없으면 {@code null}
     */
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

    /**
     * 선수·팀 번호를 읽고 숫자가 아니거나 허용 최솟값보다 작으면 즉시 실패시킨다.
     * 선수 번호는 0 이상, 팀 번호는 1 이상을 허용한다.
     *
     * @param node 필드가 들어 있는 JSON 객체
     * @param fieldName 읽을 필드 이름
     * @param minimumValue 허용하는 최솟값
     * @return 검증된 번호
     */
    private long requiredLong(JsonNode node, String fieldName, long minimumValue) {
        JsonNode value = node.path(fieldName);
        if (!value.isNumber() || value.asLong() < minimumValue) {
            throw new IllegalStateException("API-Football field is missing: " + fieldName);
        }
        return value.asLong();
    }

}
