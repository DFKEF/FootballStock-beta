package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import java.math.BigDecimal;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/**
 * <h2>API-Football에서 킥오프 전 1X2 배당률을 조회한다.</h2>
 *
 * <pre>{@code
 * GET https://v3.football.api-sports.io/odds?fixture={externalFixtureId}
 * 헤더: x-apisports-key
 * }</pre>
 *
 * <p>킥오프 30분 전에는 등록된 배당률 조회 구현 중 이 클래스를 먼저 호출한다.<br>
 * 무료 티어는 최근 7일 배당률만 제공하므로 현재 시즌 라이브 경기에서 사용한다.</p>
 *
 * <p><strong>호출하는 곳</strong><br>
 * {@code APIbasedSyncService.fetchAndSnapshotOdds}가 {@code List<FixtureOddsProvider>}를 {@code @Order} 순서로 돌 때 첫 번째로 부른다
 * (킥오프 30분 전 사전 확인, FT인데 odds가 없을 때).</p>
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class ApiFootballFixtureOddsProvider implements FixtureOddsProvider {

    private static final String MATCH_WINNER_BET = "Match Winner";

    private final RestClient apiFootballRestClient;

    @Override
    public String providerKey() {
        return "API_FOOTBALL";
    }

    /**
     * <h4>외부 경기의 Match Winner 배당률을 표준 값으로 변환한다.</h4>
     *
     * <p><strong>배당률 선택</strong><br>
     * 북메이커가 여러 개면 첫 번째 북메이커를 사용한다.<br>
     * {@code Match Winner}의 홈 승·무승부·원정 승 값을 1,000배 정수로 변환한다.</p>
     *
     * <p><strong>빈 값</strong><br>
     * 응답이나 1X2 값이 없으면 빈 값을 반환한다.<br>
     * 재시도 대상이 아닌 HTTP 4xx도 빈 값으로 처리한다.</p>
     *
     * <p><strong>호출부로 전달하는 오류</strong><br>
     * 연결 오류와 HTTP 408·429·499·5xx는 호출부가 {@code ERROR}로 처리하도록 전달한다.</p>
     *
     * {@inheritDoc}
     */
    @Override
    public Optional<OddsQuote> fetchPreKickoff(Fixture fixture) {
        // 정본 경기 번호로 프리매치 북메이커 odds를 조회한다.
        JsonNode responseBody;
        try {
            responseBody = apiFootballRestClient.get()
                    .uri("/odds?fixture={fixture}", fixture.getExternalFixtureId())
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException exception) {
            if (ApiFootballFixtureProvider.isRetryable(exception)) {
                throw exception;
            }

            // 재시도해도 달라지지 않을 4xx는 이 공급자가 odds를 제공하지 못한 것으로 본다.
            log.warn("API-Football odds request rejected. fixtureId={}, status={}",
                    fixture.getId(), exception.getStatusCode().value());
            return Optional.empty();
        }

        // HTTP 200이어도 본문 errors.requests가 차 있으면 일일 요청 한도 소진이다. 상위가 다음 UTC 0시까지 멈추도록 전용 예외로 올린다.
        JsonNode requestsError = responseBody.path("errors").path("requests");
        if (!requestsError.isMissingNode()
                && !requestsError.isNull()
                && !requestsError.asString().isBlank()) {
            throw new ApiFootballRequestLimitException(
                    "API-Football request limit exceeded: " + requestsError);
        }

        // odds가 아직 열리지 않은 경기는 response가 비어 있다.
        JsonNode bookmakerList = responseBody.path("response").path(0).path("bookmakers");
        if (bookmakerList.isEmpty()) {
            log.warn("API-Football odds not available. fixtureId={}, externalFixtureId={}",
                    fixture.getId(), fixture.getExternalFixtureId());
            return Optional.empty();
        }

        // 첫 번째 북메이커의 1X2 bet에서 Home·Draw·Away 값을 꺼낸다.
        JsonNode matchWinnerValues = bookmakerList.path(0).path("bets").valueStream()
                .filter(bet -> MATCH_WINNER_BET.equals(bet.path("name").asString()))
                .findFirst()
                .map(bet -> bet.path("values"))
                .orElse(null);
        if (matchWinnerValues == null || matchWinnerValues.isEmpty()) {
            log.warn("API-Football odds has no 1X2 bet. fixtureId={}, externalFixtureId={}",
                    fixture.getId(), fixture.getExternalFixtureId());
            return Optional.empty();
        }

        return Optional.of(new OddsQuote(
                oddMilli(matchWinnerValues, "Home"),
                oddMilli(matchWinnerValues, "Draw"),
                oddMilli(matchWinnerValues, "Away")
        ));
    }

    /**
     * 문자열 decimal odds(예: {@code "1.57"})를 × 1,000 정수({@code 1570})로 환산한다. 값이 없으면 실패시킨다.
     * <p>
     * 소수 넷째 자리 이하가 남으면 {@code longValueExact}가 예외를 던진다.
     */
    private long oddMilli(JsonNode valueList, String valueName) {
        String odd = valueList.valueStream()
                .filter(item -> valueName.equals(item.path("value").asString()))
                .findFirst()
                .map(item -> item.path("odd").asString())
                .orElseThrow(() -> new IllegalStateException(
                        "API-Football 1X2 odds is missing a value: " + valueName));
        return new BigDecimal(odd).movePointRight(3).longValueExact();
    }
}
