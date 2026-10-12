package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.FixtureSnapshot;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/**
 * <h2>API-Football 자동 경기 탐색과 라이브 폴링을 담당한다.</h2>
 *
 * <p><strong>담당 API</strong></p>
 * <ul>
 *     <li>{@code /players/squads}: 선수의 소속 후보 팀 조회</li>
 *     <li>{@code /fixtures}: 팀별 향후 일정 조회</li>
 *     <li>{@code /fixtures?ids=...}: 폴링 경기의 상태·이벤트·선수 스탯 통합 조회</li>
 * </ul>
 *
 * <p><strong>호출 책임</strong><br>
 * 외부 호출과 재시도는 이 클래스에서 처리한다.<br>
 * 이벤트·스탯 변환기는 전달받은 JSON만 변환하며 같은 경기를 다시 요청하지 않는다.</p>
 *
 * <p><strong>호출하는 곳</strong></p>
 * <ul>
 *     <li>{@code fetchCandidateTeams}: {@code ApiFootballListingDataProvider.fetchClubTeams}(상장 프로필·소속 동기화)</li>
 *     <li>{@code fetchUpcomingByTeam}: {@code APIbasedSyncService.synchronize}(자정·기동·30분 재시도·30분 전 사전 확인)</li>
 *     <li>{@code fetchByIds}: {@code LiveEventPollingScheduler.pollLiveFixtures}, {@code FixtureSettlementService.finalCheck},
 *         {@code APIbasedSyncService.registerFixture}(관리자 API 경기 등록)</li>
 *     <li>{@code isRetryable}: {@code ApiFootballFixtureOddsProvider}(odds 조회 오류 분류)</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApiFootballFixtureProvider {

    private static final int UPCOMING_FIXTURE_LIMIT = 20;
    private static final int MAX_FIXTURE_IDS_PER_REQUEST = 20;
    private static final int MAX_REQUEST_ATTEMPTS = 3;
    private static final Duration FIRST_RETRY_DELAY = Duration.ofSeconds(1);
    private static final Duration SECOND_RETRY_DELAY = Duration.ofSeconds(3);

    private final RestClient apiFootballRestClient;

    /**
     * <h4>선수의 현재 소속 후보를 {@code /players/squads}에서 조회한다.</h4>
     *
     * <p><strong>응답 처리</strong></p>
     * <ul>
     *     <li>존재하지 않는 선수: {@code response: []}를 경고 로그로 남기고 빈 목록 반환</li>
     *     <li>팀 응답에 요청한 선수가 없음: 잘못된 응답으로 간주해 예외 발생</li>
     * </ul>
     *
     * @param externalPlayerId API-Football 선수 번호
     * @return 국가대표를 포함한 현재 소속 후보
     */
    public List<TeamCandidate> fetchCandidateTeams(long externalPlayerId) {
        JsonNode responseBody = fetchWithRetry(
                "/players/squads?player={player}", externalPlayerId);

        // 저장된 외부 선수 번호가 API에서 사라졌다면 후속 조사가 가능하도록 기록한다.
        JsonNode squadListNode = responseBody.path("response");
        if (!squadListNode.isArray()) {
            throw new IllegalStateException("API-Football player squad response is missing. playerId=" + externalPlayerId);
        }
        if (squadListNode.isEmpty()) {
            log.warn("API-Football player squad not found. externalPlayerId={}",
                    externalPlayerId);
        }

        // 국가대표팀과 클럽팀이 함께 올 수 있으므로 여기서는 후보를 버리지 않는다.
        // 후보 선수의 이름은 선택에 쓰지 않는다. 표시 이름은 선수 프로필에서 별도로 확인한다.
        Map<Long, TeamCandidate> candidateMap = new LinkedHashMap<>();
        squadListNode.valueStream().forEach(teamItem -> {
            JsonNode team = teamItem.path("team");

            JsonNode player = teamItem.path("players").valueStream()
                    .filter(item -> item.path("id").asLong() == externalPlayerId)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "API-Football squad item does not contain requested player. playerId="
                                    + externalPlayerId));

            long externalTeamId = requiredLong(team, "id");
            candidateMap.put(externalTeamId, new TeamCandidate(
                    externalTeamId,
                    requiredText(team, "name"),
                    nullableText(player, "name"),
                    nullableText(player, "position"),
                    nullableText(player, "photo")
            ));
        });
        return List.copyOf(candidateMap.values());
    }

    /**
     * 팀 하나의 지정 UTC 날짜 구간 경기를 조회한다.
     * API-Football의 {@code next} 조건으로 시즌 경계를 API에 맡기고,
     * 반환된 예정 경기에서 호출자가 요청한 날짜 범위만 남긴다.
     *
     * @param externalTeamId API-Football 팀 번호
     * @param from 조회 시작 UTC 날짜
     * @param to 조회 종료 UTC 날짜
     * @return 해당 팀의 fixture 스냅샷
     */
    public List<FixtureSnapshot> fetchUpcomingByTeam(
            long externalTeamId,
            LocalDate from,
            LocalDate to
    ) {
        JsonNode responseBody = fetchWithRetry(
                "/fixtures?team={team}&next={next}",
                externalTeamId,
                UPCOMING_FIXTURE_LIMIT
        );
        return normalizeFixtureList(responseBody.path("response")).stream()
                .filter(snapshot -> {
                    LocalDate kickoffDate = snapshot.kickoffAt()
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate();
                    return !kickoffDate.isBefore(from) && !kickoffDate.isAfter(to);
                })
                .toList();
    }

    /**
     * <h4>외부 경기 번호를 20개씩 조회해 하나의 스냅샷 Map으로 합친다.</h4>
     *
     * <p><strong>20개씩 나누는 이유</strong><br>
     * 이 애플리케이션이 한 번의 {@code ids} 요청에 묶는 최대 크기다.</p>
     *
     * <p><strong>응답 재사용</strong><br>
     * 각 응답에는 상태·이벤트·선수 스탯이 함께 들어 있다.<br>
     * 이후 변환기는 이 응답을 공유하고 같은 경기를 다시 호출하지 않는다.</p>
     *
     * <p><strong>묶음별 실패 처리</strong><br>
     * 재시도 후에도 실패한 묶음은 경고 로그를 남긴다.<br>
     * 나머지 묶음은 계속 조회하므로 반환 Map에는 성공한 경기만 들어갈 수 있다.<br>
     * 응답 본문의 {@code errors.requests}는 상위 서비스가 일일 요청을 중지하도록 그대로 전달한다.</p>
     *
     * @param externalFixtureIdList API-Football 경기 번호 목록
     * @return 외부 경기 번호를 키로 한 통합 스냅샷
     */
    public Map<String, FixtureSnapshot> fetchByIds(List<String> externalFixtureIdList) {
        if (externalFixtureIdList == null || externalFixtureIdList.isEmpty()) {
            return Map.of();
        }

        List<String> distinctFixtureIdList = externalFixtureIdList.stream()
                .distinct()
                .toList();

        Map<String, FixtureSnapshot> snapshotMap = new LinkedHashMap<>();
        for (int fromIndex = 0; fromIndex < distinctFixtureIdList.size();
             fromIndex += MAX_FIXTURE_IDS_PER_REQUEST) {

            int toIndex = Math.min(
                    fromIndex + MAX_FIXTURE_IDS_PER_REQUEST,
                    distinctFixtureIdList.size());
            // 최대 20개 경기 번호 묶음. 요청에는 1-2-3처럼 하이픈으로 이어 붙여 보낸다.
            List<String> batchFixtureIdList = distinctFixtureIdList.subList(fromIndex, toIndex);

            try {
                JsonNode responseBody = fetchWithRetry(
                        "/fixtures?ids={ids}", String.join("-", batchFixtureIdList));
                normalizeFixtureList(responseBody.path("response"))
                        .forEach(snapshot -> snapshotMap.put(snapshot.externalFixtureId(), snapshot));
            } catch (ApiFootballRequestLimitException exception) {
                // 요청 한도 초과는 상위 폴링 전체를 멈춰야 하므로 묶음 실패로 삼키지 않는다.
                throw exception;
            } catch (RuntimeException exception) {
                log.error("API-Football fixture batch failed after retries. fixtureIds={}",
                        batchFixtureIdList, exception);
            }
        }
        return Map.copyOf(snapshotMap);
    }

    /*
        PRIVATE
     */

    /**
     * <h4>API 경기 배열을 내부 스냅샷 목록으로 변환한다.</h4>
     *
     * <p>일정 조회와 라이브 조회가 같은 변환 규칙을 사용하도록
     * 배열 순회의 공통 진입점을 이 메서드에 둔다.</p>
     *
     * @param fixtureListNode {@code /fixtures} 응답의 {@code response} 배열
     * @return API 순서를 유지한 경기 스냅샷 목록
     */
    private List<FixtureSnapshot> normalizeFixtureList(JsonNode fixtureListNode) {
        return fixtureListNode.valueStream()
                .map(this::normalizeFixture)
                .toList();
    }

    /**
     * <h4>API 경기 한 건을 일정·상태·이벤트·스탯 스냅샷으로 변환한다.</h4>
     *
     * <p>이후 단계는 변환된 스냅샷을 공유한다.<br>
     * 같은 경기의 상태·이벤트·스탯을 따로 조회하지 않는다.</p>
     *
     * @param item {@code /fixtures} 응답의 경기 한 건
     * @return 일정 동기화와 라이브 수집이 함께 사용할 스냅샷
     */
    private FixtureSnapshot normalizeFixture(JsonNode item) {
        JsonNode fixture = item.path("fixture");
        JsonNode league = item.path("league");
        JsonNode homeTeam = item.path("teams").path("home");
        JsonNode awayTeam = item.path("teams").path("away");

        return new FixtureSnapshot(
                requiredText(fixture, "id"),
                requiredLong(league, "id"),
                requiredText(league, "name"),
                requiredLong(homeTeam, "id"),
                requiredText(homeTeam, "name"),
                requiredLong(awayTeam, "id"),
                requiredText(awayTeam, "name"),
                Instant.parse(requiredText(fixture, "date")),
                normalizeStatus(requiredText(fixture.path("status"), "short")),
                item.path("events"),
                item.path("players")
        );
    }

    /**
     * <h4>API-Football 상태 코드를 내부 경기 상태로 변환한다.</h4>
     *
     * <p>모르는 코드는 임의 상태로 저장하지 않는다.<br>
     * 잘못된 정산으로 이어지지 않도록 즉시 예외를 발생시킨다.</p>
     *
     * <p>{@code SUSP}(중단)·{@code INT}(일시 중단)는 재개될 수 있어 {@code LIVE}로 계속 추적하고,
     * {@code AET}·{@code PEN}(연장·승부차기 뒤 종료)은 {@code FINISHED}로 본다.</p>
     *
     * @param statusShort API-Football {@code fixture.status.short}
     * @return 기존 경기 도메인 상태
     */
    private FixtureStatus normalizeStatus(String statusShort) {
        return switch (statusShort) {
            case "NS" -> FixtureStatus.SCHEDULED;
            case "1H", "HT", "2H", "ET", "BT", "P", "LIVE", "SUSP", "INT" ->
                    FixtureStatus.LIVE;
            case "FT", "AET", "PEN" -> FixtureStatus.FINISHED;
            case "TBD", "PST", "CANC", "ABD", "AWD", "WO" -> FixtureStatus.VOID;
            default -> throw new IllegalStateException(
                    "Unmapped API-Football fixture status: " + statusShort);
        };
    }

    /**
     * <h4>API 요청을 최대 세 번 실행한다.</h4>
     *
     * <p><strong>재시도 대상</strong><br>
     * 일시적인 연결 실패와 HTTP 408·429·499·5xx를 다시 시도한다.</p>
     *
     * <p><strong>즉시 실패 대상</strong><br>
     * 그 밖의 HTTP 오류는 재시도하지 않고 호출부로 전달한다.</p>
     *
     * <p>응답 본문 검증({@code validateResponse}) 실패는 재시도하지 않고 바로 호출부로 전달한다.</p>
     *
     * @param uri RestClient URI 템플릿
     * @param uriVariables URI 템플릿에 채울 값
     * @return 오류 필드까지 검증한 응답 본문
     */
    private JsonNode fetchWithRetry(String uri, Object... uriVariables) {
        RuntimeException lastException = null;
        for (int attempt = 1; attempt <= MAX_REQUEST_ATTEMPTS; attempt++) {
            try {

                // 요청이 성공해도 API 본문의 errors가 채워졌다면 실패로 처리한다.
                JsonNode responseBody = apiFootballRestClient.get()
                        .uri(uri, uriVariables)
                        .retrieve()
                        .body(JsonNode.class);

                validateResponse(responseBody);
                return responseBody;

            } catch (RestClientResponseException exception) {

                lastException = exception;
                if (!isRetryable(exception) || attempt == MAX_REQUEST_ATTEMPTS) {
                    throw exception;
                }
                waitBeforeRetry(attempt, retryAfter(exception));

            } catch (ResourceAccessException exception) {

                lastException = exception;
                if (attempt == MAX_REQUEST_ATTEMPTS) {
                    throw exception;
                }
                waitBeforeRetry(attempt, null);

            }
        }
        // 위 반복은 마지막 시도에서 반환하거나 예외를 던지므로 정상 흐름에서는 여기까지 오지 않는다.
        throw new IllegalStateException("API-Football request failed: " + uri, lastException);
    }

    /**
     * HTTP 상태만으로 다시 시도해 볼 수 있는 일시적 실패인지 판단한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #fetchWithRetry}, {@code ApiFootballFixtureOddsProvider.fetchPreKickoff}
     * (재시도 대상 오류는 호출부로 올리고, 나머지 4xx는 odds 없음으로 처리).
     *
     * @param exception API가 HTTP 오류로 응답한 예외
     * @return 408·429·499 또는 5xx 응답이면 {@code true}
     */
    static boolean isRetryable(RestClientResponseException exception) {
        int statusCode = exception.getStatusCode().value();
        return statusCode == 408 || statusCode == 429 || statusCode == 499 || statusCode >= 500;
    }

    /**
     * <h4>HTTP 429의 {@code Retry-After}를 재시도 대기 시간으로 변환한다.</h4>
     *
     * <p>숫자 초 단위만 지원한다.<br>
     * 헤더가 없거나 HTTP 날짜 형식이면 기본 간격을 사용하도록 {@code null}을 반환한다.</p>
     *
     * @param exception 429 HTTP 응답 예외
     * @return API가 요구한 대기 시간, 사용할 수 없으면 {@code null}
     */
    private Duration retryAfter(RestClientResponseException exception) {
        if (exception.getStatusCode().value() != 429 || exception.getResponseHeaders() == null) {
            return null;
        }

        String retryAfter = exception.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER);
        if (retryAfter == null) {
            return null;
        }
        try {
            return Duration.ofSeconds(Long.parseLong(retryAfter));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * <h4>다음 API 재시도 전까지 현재 스레드를 대기시킨다.</h4>
     *
     * <p><strong>대기 시간</strong><br>
     * API가 지정한 시간이 있으면 그 값을 사용한다.<br>
     * 지정값이 없으면 첫 실패 뒤 1초, 두 번째 실패 뒤 3초를 기다린다.</p>
     *
     * <p><strong>스레드 중단</strong><br>
     * 대기 중 인터럽트가 발생하면 중단 상태를 복구하고 재시도를 끝낸다.</p>
     *
     * @param failedAttempt 방금 실패한 요청 횟수
     * @param retryAfter API가 지정한 대기 시간, 없으면 {@code null}
     */
    private void waitBeforeRetry(int failedAttempt, Duration retryAfter) {
        Duration delay = retryAfter != null
                ? retryAfter
                : failedAttempt == 1 ? FIRST_RETRY_DELAY : SECOND_RETRY_DELAY;
        try {
            Thread.sleep(delay);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("API-Football retry interrupted", exception);
        }
    }

    /**
     * <h4>HTTP 성공 응답의 본문과 API 오류 필드를 검증한다.</h4>
     *
     * <p>본문이 비었거나 {@code errors}가 있으면 성공으로 처리하지 않는다.<br>
     * {@code errors.requests}는 일일 요청 한도 소진을 나타내는 전용 예외로 구분한다.</p>
     *
     * @param responseBody 검사할 API 응답 본문
     */
    private void validateResponse(JsonNode responseBody) {
        if (responseBody == null || responseBody.isEmpty()) {
            throw new IllegalStateException("No response from API-FOOTBALL.");
        }
        JsonNode errors = responseBody.path("errors");
        JsonNode requestsError = errors.path("requests");
        if (!requestsError.isMissingNode()
                && !requestsError.isNull()
                && !requestsError.asString().isBlank()) {
            throw new ApiFootballRequestLimitException(
                    "API-Football request limit exceeded: " + requestsError);
        }
        if (!errors.isEmpty()) {
            throw new IllegalStateException(
                    "API-Football returned errors: " + errors);
        }
    }

    /**
     * 필수 양수 번호 필드를 읽고, 누락·잘못된 값이면 해당 필드 이름과 함께 실패시킨다.
     *
     * @param node 필드가 들어 있는 JSON 객체
     * @param fieldName 읽을 필드 이름
     * @return 검증된 양수 값
     */
    private long requiredLong(JsonNode node, String fieldName) {
        JsonNode value = node.path(fieldName);
        if (!value.isNumber() || value.asLong() <= 0) {
            throw new IllegalStateException("API-Football field is missing: " + fieldName);
        }
        return value.asLong();
    }

    /**
     * 필수 문자열 필드를 읽고, 누락·빈 문자열이면 해당 필드 이름과 함께 실패시킨다.
     *
     * @param node 필드가 들어 있는 JSON 객체
     * @param fieldName 읽을 필드 이름
     * @return 검증된 문자열
     */
    private String requiredText(JsonNode node, String fieldName) {
        String value = node.path(fieldName).asString();
        if (value.isBlank()) {
            throw new IllegalStateException("API-Football field is missing: " + fieldName);
        }
        return value;
    }

    /**
     * 선택 문자열 필드를 읽되, JSON null·누락·빈 문자열은 모두 Java {@code null}로 통일한다.
     *
     * @param node 필드가 들어 있는 JSON 객체
     * @param fieldName 읽을 필드 이름
     * @return 실제 문자열 또는 값이 없을 때 {@code null}
     */
    private String nullableText(JsonNode node, String fieldName) {
        JsonNode value = node.path(fieldName);
        return value.isNull() || value.isMissingNode() || value.asString().isBlank()
                ? null
                : value.asString();
    }


}
