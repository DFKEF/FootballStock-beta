package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.domain.FixtureStatus;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/** API-Football 경기 상태 묶음 조회 어댑터. */
@Component
@RequiredArgsConstructor
public class ApiFootballFixtureStatusProvider {

    private static final int MAX_FIXTURE_IDS_PER_REQUEST = 20;

    private final RestClient apiFootballRestClient;

    /**
     * 정본 경기 번호 묶음을 한 번에 조회해 내부 상태로 정규화한다.
     *
     * @param externalFixtureIdList API-Football 경기 번호
     * @return 정본 경기 번호별 상태
     */
    public Map<String, FixtureStatus> fetchStatuses(List<String> externalFixtureIdList) {
        // 조회할 경기가 없으면 API 요청을 만들지 않는다.
        if (externalFixtureIdList == null || externalFixtureIdList.isEmpty()) {
            return Map.of();
        }

        // 같은 경기 번호를 한 요청 묶음에 중복해서 보내지 않는다.
        List<String> distinctFixtureIdList = externalFixtureIdList.stream()
                .distinct()
                .toList();

        /*
            API-Football의 ids 파라미터는 요청당 경기 ID를 최대 20개까지 허용하므로,
            20개씩 나눠 호출하고 각 응답을 하나의 Map에 누적한다.
         */
        Map<String, FixtureStatus> statusMap = new LinkedHashMap<>();
        for (int fromIndex = 0; fromIndex < distinctFixtureIdList.size();
             fromIndex += MAX_FIXTURE_IDS_PER_REQUEST) {
            int toIndex = Math.min(fromIndex + MAX_FIXTURE_IDS_PER_REQUEST,
                    distinctFixtureIdList.size());
            statusMap.putAll(fetchBatch(distinctFixtureIdList.subList(fromIndex, toIndex)));
        }
        return Map.copyOf(statusMap);
    }

    private Map<String, FixtureStatus> fetchBatch(List<String> externalFixtureIdList) {
        // API-Football의 ids 형식에 맞춰 한 배치의 경기 번호를 하이픈으로 연결한다.
        String ids = String.join("-", externalFixtureIdList);

        // 한 배치의 최신 경기 상태를 외부 API에서 조회한다.
        JsonNode responseBody = apiFootballRestClient.get()
                .uri("/fixtures?ids={ids}", ids)
                .retrieve()
                .onStatus(status -> !status.is2xxSuccessful(),
                        (request, response) -> {
                            throw new IllegalStateException(
                                    "API-Football request failed with status: " + response.getStatusCode());
                        })
                .body(JsonNode.class);

        validateResponse(responseBody);

        // 외부 상태 코드를 내부 FixtureStatus로 바꿔 경기 번호별로 모은다.
        Map<String, FixtureStatus> statusMap = new LinkedHashMap<>();
        responseBody.path("response").valueStream().forEach(item -> {
            String externalFixtureId = requiredText(item.path("fixture"), "id");
            String statusShort = requiredText(item.path("fixture").path("status"), "short");
            statusMap.put(externalFixtureId, normalizeStatus(statusShort));
        });
        return statusMap;
    }

    private FixtureStatus normalizeStatus(String statusShort) {
        return switch (statusShort) {
            case "TBD", "NS" -> FixtureStatus.SCHEDULED;
            case "1H", "HT", "2H", "ET", "BT", "P", "LIVE" -> FixtureStatus.LIVE;
            case "FT", "AET", "PEN" -> FixtureStatus.FINISHED;
            case "PST", "CANC", "ABD", "SUSP", "INT", "AWD", "WO" -> FixtureStatus.VOID;
            default -> throw new IllegalStateException(
                    "Unmapped API-Football fixture status: " + statusShort);
        };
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

    private String requiredText(JsonNode node, String fieldName) {
        String value = node.path(fieldName).asString();
        if (value.isBlank()) {
            throw new IllegalStateException("API-Football field is missing: " + fieldName);
        }
        return value;
    }
}
