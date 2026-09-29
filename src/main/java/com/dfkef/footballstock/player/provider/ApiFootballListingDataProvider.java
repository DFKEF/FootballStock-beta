package com.dfkef.footballstock.player.provider;

import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.PlayerListingInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * {@link ListingDataProvider}의 API-Football 구현 — 공용 {@code apiFootballRestClient} 사용.
 * <p>
 * {@link ApiFootballPlayerStatsProvider}와 같은 base URL·인증 헤더를 공유하므로
 * {@code APIFootballClientConfig}의 Bean을 그대로 주입받는다.
 * <p>
 * 아직 실측으로 확인하지 못한 것 (문서 주장을 계약으로 굳히지 않는다):
 * <ul>
 *   <li>{@code /fixtures?team&season}의 {@code paging.total} — 팀·시즌이 한 페이지에
 *       다 오는지. 퍼거슨 표본 2건은 {@code total=1}이었지만 전 팀·시즌 보장은 아니다
 *   <li>{@code /leagues?season}이 해당 시즌만 주는지, 전체 {@code seasons[]}를 주는지
 *   <li>무료 티어의 시즌 창이 {@code /players}와 같은지 — {@code /fixtures} 단독 실측이 없다
 * </ul>
 * <p>
 * <b>{@code @Primary}인 이유</b> — 같은 인터페이스를 구현한 {@code ManualPlayerDataProvider}(개발자 모드 수동 상장용)가 있어,
 * 인터페이스 타입으로 주입받을 때 이 클래스가 기본으로 선택되게 한다.
 * <br><b>호출하는 곳</b> — {@code AdminPlayerController}가 이 구현체를 {@code ListingService}의 상장·확인 메서드에 넘긴다.
 */
@Primary
@Component
@RequiredArgsConstructor
@Slf4j
public class ApiFootballListingDataProvider implements ListingDataProvider {

    private final RestClient apiFootballRestClient;

    @Override
    public String providerKey() {
        return "API_FOOTBALL";
    }

    /**
     * {@inheritDoc}
     * <p>
     * <b>흐름</b> — {@code /players/seasons}로 스탯이 있는 시즌 목록을 받아 가장 최근 시즌을 고르고,
     * {@code /players?id&season} 응답의 첫 선수·첫 통계 조각에서 이름·사진·팀·포지션을 뽑는다. API 호출 2번.
     */
    @Override
    public PlayerListingInfo fetchPlayerListingInfo(long externalPlayerId) {
        int latestSeason = fetch("/players/seasons?player={player}", externalPlayerId)
                .path("response").valueStream()
                .mapToInt(JsonNode::asInt)
                .max()
                .orElseThrow(() -> new IllegalStateException(
                        "player season not found. playerId=" + externalPlayerId));

        JsonNode playerResponse = fetch(
                "/players?id={id}&season={season}", externalPlayerId, latestSeason)
                .path("response").path(0);
        JsonNode player = playerResponse.path("player");
        JsonNode statistics = playerResponse.path("statistics").path(0);

        if (player.isEmpty() || statistics.isEmpty()) {
            throw new IllegalStateException(
                    "API-Football returned no player. playerId=" + externalPlayerId);
        }

        // ponytail: 관리자 확인용이므로 API가 앞에 둔 최근 시즌 통계 조각 하나만 표시한다.
        return new PlayerListingInfo(
                externalPlayerId,
                player.path("name").asString(),
                player.path("photo").asString(),
                statistics.path("team").path("name").asString(),
                statistics.path("games").path("position").asString());
    }

    /**
     * {@inheritDoc}
     * <p>
     * {@code GET /teams?id={id}} → {@code response[0].team}에서 {@code id}·{@code name}·
     * {@code logo}·{@code national}을 뽑는다. 창단연도·경기장은 사용하지 않는다.
     * <p>
     * 빈 응답을 그냥 매핑하면 {@code national=false}인 유령 팀이 카탈로그에 저장되므로 실패시킨다.
     */
    @Override
    public TeamInfo fetchTeam(long apiFootballTeamId) {
        JsonNode team = fetch("/teams?id={id}", apiFootballTeamId)
                .path("response").path(0).path("team");

        if (team.isEmpty()) {
            throw new IllegalStateException(
                    "API-Football returned no team. teamId=" + apiFootballTeamId);
        }

        return new TeamInfo(
                team.path("id").asLong(),
                team.path("name").asString(),
                team.path("logo").asString(),
                team.path("national").asBoolean());
    }

    /**
     * {@inheritDoc}
     * <p>
     * {@code GET /transfers?player={id}} → {@code response[0].transfers[]}.
     * {@code date}·{@code teams.out.id}·{@code teams.in.id}만 쓰고 {@code type}은 버린다.
     * 날짜 오름차순으로 정렬해 반환한다 — 응답 순서를 신뢰하지 않는다.
     */
    @Override
    public List<TransferRecord> fetchTransfers(long apiFootballPlayerId) {
        return fetch("/transfers?player={player}", apiFootballPlayerId)
                .path("response").path(0).path("transfers")
                .values().stream()
                .map(node -> new TransferRecord(
                        LocalDate.parse(node.path("date").asString()),
                        node.path("teams").path("out").path("id").asLong(),
                        node.path("teams").path("in").path("id").asLong()))
                .sorted(Comparator.comparing(TransferRecord::date))
                .toList();
    }

    /**
     * {@inheritDoc}
     * <p>
     * {@code GET /fixtures?team={id}&season={year}}. {@code status}·날짜 파라미터를 걸지 않고
     * 전부 받아 {@link TeamSeasonFixture}로 정규화한다. 필터는 호출부가 메모리에서 한다.
     */
    @Override
    public List<TeamSeasonFixture> fetchTeamSeasonFixtures(long apiFootballTeamId, int seasonYear) {
        JsonNode responseBody =
                fetch("/fixtures?team={team}&season={season}", apiFootballTeamId, seasonYear);

        // ponytail: 첫 페이지만 읽는다. 조용히 잘리면 분모 G가 틀린 채 E[S]₀·D로 영구 동결되므로
        // 2페이지가 실제로 관측되면 그때 paging.current < paging.total 순회를 넣는다
        int totalPages = responseBody.path("paging").path("total").asInt();
        if (totalPages > 1) {
            throw new IllegalStateException(
                    "API-Football fixtures response is paged. teamId=" + apiFootballTeamId
                            + " season=" + seasonYear + " pages=" + totalPages);
        }

        return responseBody.path("response").values().parallelStream()
                .map(node -> new TeamSeasonFixture(
                        node.path("fixture").path("id").asLong(),
                        OffsetDateTime.parse(node.path("fixture").path("date").asString()).toLocalDate(),
                        node.path("league").path("id").asLong(),
                        node.path("fixture").path("status").path("short").asString()))
                .toList();
    }

    /**
     * {@inheritDoc}
     * <p>
     * {@code GET /leagues?season={year}} → 각 {@code response[]}의 {@code seasons[]}에서
     * <b>{@code year == seasonYear}인 원소를 직접 골라</b> {@code start}·{@code end}를 취한다.
     * 배열의 첫 원소를 쓰지 않으므로 API가 해당 시즌만 주든 전체 시즌을 주든 같게 동작한다.
     */
    @Override
    public List<CompetitionCalendar> fetchSeasonCalendar(int seasonYear) {
        return fetch("/leagues?season={season}", seasonYear)
                .path("response").values().parallelStream()
                .flatMap(node -> node.path("seasons").valueStream()
                        .filter(season -> season.path("year").asInt() == seasonYear)
                        .map(season -> new CompetitionCalendar(
                                node.path("league").path("id").asLong(),
                                LocalDate.parse(season.path("start").asString()),
                                LocalDate.parse(season.path("end").asString()))))
                .toList();
    }

    /**
     * 호출과 응답 봉투 검사 — 조회들이 같은 방식으로 실패하게 한 곳에 모았다.
     * <p>
     * 2xx가 아니거나, 본문이 비었거나, {@code errors}에 무엇이 들어 있으면(일일 한도 초과 등) 예외를 던진다.
     * 재시도는 하지 않는다 — 상장은 관리자가 결과를 보고 다시 요청하는 흐름이다.
     */
    private JsonNode fetch(String uri, Object... uriVariables) {
        JsonNode responseBody = apiFootballRestClient.get()
                .uri(uri, uriVariables)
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

        log.debug("API-Football listing data received. uri={}", uri);
        return responseBody;
    }
}
