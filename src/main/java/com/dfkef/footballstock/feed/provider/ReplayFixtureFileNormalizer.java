package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * 업로드한 리플레이 JSON을 내부 리플레이 파일 형식으로 맞춘다.
 * <p>
 * <b>왜 있나</b> — 리플레이 재생({@code ReplayBasedSyncService}·{@code ReplayProvider})은 내부 형식
 * ({@code externalFixtureId}·{@code events}·{@code stats}·{@code ratingSnapshots})만 읽는다. API-Football
 * {@code /fixtures?id=} 응답을 그대로 올려도 재생할 수 있도록, 보관하기 전에 한 번 내부 형식으로 옮긴다.
 * <p>
 * <b>호출하는 곳</b> — {@code ReplayFixtureFileService.upload}(새 업로드), 같은 클래스의 기존 파일 비교·보완
 * (예전에 보관한 파일도 같은 형식으로 맞춘 뒤 비교한다).
 * <p>
 * <b>변환 규칙</b>
 * <ul>
 *   <li>골 — 자책골·실축 PK는 넣지 않는다. 도움이 있으면 ASSIST 이벤트를 하나 더 만든다.</li>
 *   <li>카드 — 옐로·레드만 넣는다.</li>
 *   <li>교체 — {@code player}가 나간 선수(SUB_OUT), {@code assist}가 들어온 선수(SUB_IN)다.</li>
 *   <li>그 밖의 원본 행(VAR 등)은 버린다.</li>
 *   <li>선수 최종 스탯이 있으면 경기 종료 분의 평점 스냅샷 하나로도 복사한다.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class ReplayFixtureFileNormalizer {

    private final ObjectMapper objectMapper;

    /**
     * 기존 리플레이 형식은 그대로 두고 API-Football {@code /fixtures} 원본 응답만 변환한다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>이미 {@code externalFixtureId}가 있으면 내부 형식이므로 그대로 돌려준다.</li>
     *   <li>{@code response[0].fixture.id}가 없으면 원본 응답도 아니므로 그대로 돌려준다(형식 검증은 호출부 몫).</li>
     *   <li>대회·홈·원정 번호가 양수인지 확인한다. 하나라도 없으면 파일을 거절한다.</li>
     *   <li>경기 정보 → 이벤트 → 선수 스탯 → 최종 평점 스냅샷 순으로 새 JSON을 만든다.</li>
     * </ol>
     *
     * @param root 업로드했거나 보관 중인 리플레이 JSON
     * @return 내부 리플레이 형식 JSON. 변환 대상이 아니면 입력 그대로
     * @throws BusinessException 원본 응답인데 대회·팀 번호가 없을 때 {@code INVALID_REPLAY_FIXTURE_FILE}
     */
    public JsonNode normalize(JsonNode root) {
        if (!root.path("externalFixtureId").asString().isBlank()) {
            return root;
        }

        // API-Football 응답은 response 배열의 첫 항목 하나가 경기 한 건이다.
        JsonNode fixtureItem = root.path("response").path(0);
        JsonNode fixture = fixtureItem.path("fixture");
        if (!root.isObject() || !root.path("response").isArray()
                || !fixture.path("id").isNumber()) {
            return root;
        }

        // 원본 리플레이는 대회 이름이 아니라 대회 번호로 지원 여부를 검사하므로, 번호가 없으면 재생할 수 없다.
        JsonNode leagueId = fixtureItem.path("league").path("id");
        JsonNode homeId = fixtureItem.path("teams").path("home").path("id");
        JsonNode awayId = fixtureItem.path("teams").path("away").path("id");
        if (!leagueId.isNumber() || leagueId.asLong() <= 0
                || !homeId.isNumber() || homeId.asLong() <= 0
                || !awayId.isNumber() || awayId.asLong() <= 0) {
            throw new BusinessException(ErrorCode.INVALID_REPLAY_FIXTURE_FILE);
        }

        long externalFixtureId = fixture.path("id").asLong();
        long homeTeamId = homeId.asLong();
        long awayTeamId = awayId.asLong();

        ObjectNode normalized = objectMapper.createObjectNode();
        normalized.put("externalFixtureId", Long.toString(externalFixtureId));
        normalized.put("externalCompetitionId", leagueId.asLong());
        normalized.put("competition", fixtureItem.path("league").path("name").asString());
        normalized.put("homeExternalTeamId", homeTeamId);
        normalized.put("homeTeam", fixtureItem.path("teams").path("home").path("name").asString());
        normalized.put("awayExternalTeamId", awayTeamId);
        normalized.put("awayTeam", fixtureItem.path("teams").path("away").path("name").asString());
        normalized.put("kickoffAt", fixture.path("date").asString());

        ArrayNode events = normalized.putArray("events");
        fixtureItem.path("events").valueStream()
                .forEach(event -> appendEvents(events, event, externalFixtureId));

        ArrayNode stats = normalized.putArray("stats");
        fixtureItem.path("players").valueStream()
                .forEach(team -> appendStats(stats, team, homeTeamId, awayTeamId));

        // 원본에는 경기 중 평점 흐름이 없으므로, 최종 스탯을 경기 종료 분(없으면 90분)의 스냅샷 하나로 넣는다.
        if (!stats.isEmpty()) {
            ObjectNode ratingSnapshot = normalized.putArray("ratingSnapshots").addObject();
            ratingSnapshot.put("ratingSnapshotId", externalFixtureId + "-final");
            ratingSnapshot.put("minute", fixture.path("status").path("elapsed").asInt(90));
            ratingSnapshot.set("stats", stats.deepCopy());
        }

        return normalized;
    }

    /**
     * 원본 이벤트 한 행을 내부 이벤트 0~2개로 바꿔 {@code target}에 붙인다. 호출: {@link #normalize}.
     *
     * @param target 내부 {@code events} 배열
     * @param event API-Football {@code events[]} 한 행
     * @param externalFixtureId 이벤트 ID를 만들 경기 번호
     */
    private void appendEvents(ArrayNode target, JsonNode event, long externalFixtureId) {
        String type = event.path("type").asString();
        String detail = event.path("detail").asString();

        switch (type) {
            case "Goal" -> {
                if ("Own Goal".equals(detail) || "Missed Penalty".equals(detail)) {
                    return;
                }
                appendEvent(target, event, externalFixtureId, EventType.GOAL,
                        event.path("player"));
                if (event.path("assist").path("id").isNumber()) {
                    appendEvent(target, event, externalFixtureId, EventType.ASSIST,
                            event.path("assist"));
                }
            }
            case "Card" -> {
                EventType eventType = switch (detail) {
                    case "Yellow Card" -> EventType.YELLOW_CARD;
                    case "Red Card" -> EventType.RED_CARD;
                    default -> null;
                };
                if (eventType != null) {
                    appendEvent(target, event, externalFixtureId, eventType,
                            event.path("player"));
                }
            }
            case "subst" -> {
                // API-Football 교체 행은 player가 나간 선수, assist가 들어온 선수다.
                appendEvent(target, event, externalFixtureId, EventType.SUB_OUT,
                        event.path("player"));
                appendEvent(target, event, externalFixtureId, EventType.SUB_IN,
                        event.path("assist"));
            }
            default -> {
                // 확정 취소가 아닌 VAR 등 내부 이벤트로 대응되지 않는 원본 행은 재생하지 않는다.
            }
        }
    }

    /**
     * 내부 이벤트 하나를 만든다. 호출: {@link #appendEvents}.
     * <p>
     * 원본에는 이벤트 ID가 없어서, 같은 파일을 다시 변환해도 같은 값이 나오도록 경기·분·추가시간·팀·선수·원본 종류·
     * 내부 종류를 {@code |}로 이어 ID를 만든다. 골과 그 도움은 내부 종류가 달라 ID가 겹치지 않는다.
     *
     * @param target 내부 {@code events} 배열
     * @param source 원본 이벤트 행(시간·팀·종류를 읽는다)
     * @param externalFixtureId 경기 번호
     * @param eventType 만들 내부 이벤트 종류
     * @param player 이벤트의 주인공 선수 노드({@code player} 또는 {@code assist})
     */
    private void appendEvent(
            ArrayNode target,
            JsonNode source,
            long externalFixtureId,
            EventType eventType,
            JsonNode player
    ) {
        int minute = source.path("time").path("elapsed").asInt();
        long teamId = source.path("team").path("id").asLong();
        long playerId = player.path("id").asLong();
        String eventId = String.join("|",
                Long.toString(externalFixtureId),
                Integer.toString(minute),
                source.path("time").path("extra").asString(),
                Long.toString(teamId),
                Long.toString(playerId),
                source.path("type").asString(),
                source.path("detail").asString(),
                eventType.name());

        ObjectNode item = target.addObject();
        item.put("externalEventId", eventId);
        item.put("externalPlayerId", playerId);
        item.put("externalTeamId", teamId);
        item.put("playerName", player.path("name").asString());
        item.put("eventType", eventType.name());
        item.put("minute", minute);
        item.putNull("supersedesExternalEventId");
    }

    /**
     * 팀 하나의 선수별 최종 스탯을 내부 {@code stats} 행으로 붙인다. 호출: {@link #normalize}.
     * <p>
     * 홈·원정 어느 쪽도 아닌 팀 블록은 버린다. 평점이 없으면 {@code ratingMilli}를 {@code null}로 두고,
     * 있으면 소수 평점을 ×1,000 정수로 바꾼다.
     *
     * @param target 내부 {@code stats} 배열
     * @param team API-Football {@code players[]}의 팀 블록 하나
     * @param homeTeamId 홈팀 번호
     * @param awayTeamId 원정팀 번호
     */
    private void appendStats(ArrayNode target, JsonNode team, long homeTeamId, long awayTeamId) {
        long teamId = team.path("team").path("id").asLong();
        String teamSide;
        if (teamId == homeTeamId) {
            teamSide = "HOME";
        } else if (teamId == awayTeamId) {
            teamSide = "AWAY";
        } else {
            return;
        }

        team.path("players").valueStream().forEach(playerItem -> {
            JsonNode player = playerItem.path("player");
            // 경기 응답의 statistics는 이 경기 한 건뿐이라 첫 항목만 읽는다.
            JsonNode statistics = playerItem.path("statistics").path(0);
            ObjectNode item = target.addObject();
            item.put("externalPlayerId", player.path("id").asLong());
            item.put("externalTeamId", teamId);
            item.put("minutes", statistics.path("games").path("minutes").asInt());
            item.put("goals", statistics.path("goals").path("total").asInt());
            item.put("assists", statistics.path("goals").path("assists").asInt());
            JsonNode rating = statistics.path("games").path("rating");
            if (rating.isNull() || rating.isMissingNode() || rating.asString().isBlank()) {
                item.putNull("ratingMilli");
            } else {
                item.put("ratingMilli", new BigDecimal(rating.asString()).movePointRight(3).intValueExact());
            }
            item.put("redCards", statistics.path("cards").path("red").asInt());
            item.put("teamSide", teamSide);
        });
    }
}
