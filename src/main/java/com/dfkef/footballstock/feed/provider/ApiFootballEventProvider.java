package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.provider.dto.NormalizedEvent;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.feed.service.EventIngestService;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * API-Football 라이브 이벤트 어댑터 — 봇 반응에 필요한 D29 최소 수집 경로.
 * <p>
 * {@code ApiFootballFixtureProvider}가 한 번 받은 {@code /fixtures} 응답의 이벤트 배열을
 * 정규화한다. 외부 API는 이 클래스에서 다시 호출하지 않는다.
 * <p>
 * 현재 시즌 라이브에는 Pro 플랜($19/월)이 필요하다 — 무료 티어는 시즌 2022~2024만
 * 열린다 (실측 2026-07, D29).
 * <p>
 * <b>호출하는 곳</b> — {@code LiveEventPollingScheduler.pollFixture}(LIVE·FT 응답마다), {@code FixtureSettlementService.finalCheckFixture}(정산 직전 마지막 확인).
 * <p>
 * <b>흐름</b>
 * <ol>
 *   <li>응답 이벤트를 {@link NormalizedEvent}로 바꾸고 결정적 키를 붙인다({@code normalizeEvent}).</li>
 *   <li>DB의 활성 이벤트(정정되지 않은 말단)와 키로 비교해 새 키만 고른다.</li>
 *   <li>새 카드·VAR 취소가 사라진 이전 이벤트를 가리키도록 정정 대상을 연결한다({@code resolveNewEventList}).</li>
 *   <li>{@code EventIngestService.ingest}로 한 건씩 저장한다.</li>
 * </ol>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApiFootballEventProvider implements MatchEventProvider {

    private final PlayerMatchEventRepository playerMatchEventRepository;
    private final EventIngestService eventIngestService;

    @Override
    public String providerKey() {
        return "API_FOOTBALL";
    }

    /**
     * LIVE 상태인 경기 하나의 이벤트 배열을 정규화해 ingest한다.
     * 정산 직전 마지막 확인({@code FixtureSettlementService.finalCheck})에서도 같은 경로로 정정 이벤트를 받는다.
     * <p>
     * {@code GET /fixtures?ids=...} 응답에 포함된 골·카드·교체·VAR 타임라인을 받는다.
     * <ol>
     *   <li>응답의 사건을 {@link NormalizedEvent}로 정규화 — 카드 {@code detail}은
     *       {@code YELLOW_CARD}/{@code RED_CARD}에 1:1로 매핑한다
     *       {@code externalEventId}는 응답 필드 조합으로 결정적으로 생성해
     *       재폴링 시 같은 값이 나오게 한다(멱등의 전제)
     *   <li>API 선수 번호와 이름을 보존하고, 상장 선수 연결은 ingest에서 처리한다
     *   <li>{@code EventIngestService.ingest()}로 밀어넣는다 — 중복은
     *       {@code UNIQUE(provider, external_event_id)}가 걸러준다
     * </ol>
     * <p>
     * 라이브 폴링은 LIVE 응답뿐 아니라 FT 응답을 처리할 때도 이 메서드로 마지막 이벤트를 받는다.
     *
     * @param fixtureId 내부 경기 ID
     * @param eventListNode {@code /fixtures} 응답 한 건의 {@code events} 배열
     */
    public void ingestSnapshot(long fixtureId, JsonNode eventListNode) {
        /*
            1단계: 응답 사건을 NormalizedEvent로 정규화한다.
                - 골·교체는 원본 1건이 우리 2건으로 갈라지므로 flatMap으로 펼친다.
                - 갈라진 두 행 모두 키에는 원본 주인공(득점자·나간 선수) 번호를 쓰고, 뒤에 우리 종류를 붙여 둘을 구분한다.
                - 키 재료는 응답 필드만 쓴다: 배열 순서와 선수 이름은 재폴링 때 달라질 수 있다.
        */
        Map<String, NormalizedEvent> normalizedEventListMap = eventListNode.valueStream()
                .flatMap(item -> normalizeEvent(item, fixtureId))
                .collect(Collectors.toMap(
                        NormalizedEvent::externalEventId,
                        event -> event));

        // DB에 있는 이 경기·provider의 활성 이벤트(정정되지 않은 말단)를 같은 모양으로 바꿔 키로 비교한다.
        Map<String, NormalizedEvent> prevEventListMap =
                playerMatchEventRepository.findActiveEventsByFixtureIdAndProvider(fixtureId, providerKey())
                        .stream().map(
                                event -> new NormalizedEvent(
                                        event.getProvider(),
                                        event.getExternalEventId(),
                                        event.getFixture().getId(),
                                        event.getExternalPlayerId(),
                                        event.getExternalTeamId(),
                                        event.getPlayerName(),
                                        event.getEventType(),
                                        event.getMinute(),
                                        event.getSupersedesEvent() == null ? null :
                                                event.getSupersedesEvent().getExternalEventId()
                                )
                        )
                        .collect(Collectors.toMap(
                                NormalizedEvent::externalEventId,
                                event -> event));

        List<NormalizedEvent> newEventList =
                resolveNewEventList(normalizedEventListMap, prevEventListMap);

        // 만약 새 이벤트가 없다 -> 종료
        if(newEventList.isEmpty()) {
            return;
        }

        newEventList.forEach(eventIngestService::ingest);
    }

    /**
     * API 이벤트 한 건을 FootballStock의 선수 단위 이벤트로 변환한다.
     * <p>
     * 골은 득점과 도움으로, 교체는 OUT과 IN으로 나뉠 수 있으므로 단건이 아니라
     * {@link Stream}을 반환한다. 저장하지 않는 외부 이벤트는 빈 Stream으로 표현한다.
     * <p>
     * 자책골({@code Own Goal})과 실축 페널티({@code Missed Penalty})는 저장하지 않고 건너뛴다.
     * 매핑이 없는 종류·detail은 조용히 버리지 않고 {@code IllegalStateException}으로 멈춘다.
     *
     * @param item {@code /fixtures} 응답의 이벤트 한 건
     * @param fixtureId 이벤트가 속한 내부 경기 ID
     * @return 정규화된 이벤트 0개 이상
     */
    private Stream<NormalizedEvent> normalizeEvent(@NonNull JsonNode item, long fixtureId) {
        String type = item.path("type").asString();
        String detail = item.path("detail").asString();
        int minute = item.path("time").path("elapsed").asInt();
        JsonNode playerId = item.path("player").path("id");
        JsonNode playerNameNode = item.path("player").path("name");
        JsonNode assistId = item.path("assist").path("id");
        JsonNode assistNameNode = item.path("assist").path("name");
        JsonNode teamId = item.path("team").path("id");

        Long externalPlayerId = playerId.isNull() || playerId.isMissingNode() ? null : playerId.asLong();
        String playerName = playerNameNode.isNull() || playerNameNode.isMissingNode()
                ? null : playerNameNode.asString();
        Long externalAssistId = assistId.isNull() || assistId.isMissingNode() ? null : assistId.asLong();
        String assistName = assistNameNode.isNull() || assistNameNode.isMissingNode()
                ? null : assistNameNode.asString();
        Long externalTeamId = teamId.isNull() || teamId.isMissingNode() ? null : teamId.asLong();

        // 재폴링해도 같은 값이 나오는 키 재료. 마지막 조각(우리 이벤트 종류)은 with(...)가 붙인다.
        EventKey eventKey = new EventKey(
                fixtureId,
                minute,
                item.path("time").path("extra").asString(),
                externalTeamId,
                externalPlayerId,
                type,
                detail,
                externalAssistId);

        return switch (type) {
            // 골: player가 득점자, assist가 도움 선수. 도움이 있을 때만 2건이 된다.
            case "Goal" -> {
                if ("Own Goal".equals(detail) || "Missed Penalty".equals(detail)) {
                    log.warn("Skipping API-Football goal event. fixtureId={}, detail={}", fixtureId, detail);
                    yield Stream.empty();
                }
                if (!"Normal Goal".equals(detail) && !"Penalty".equals(detail)) {
                    throw new IllegalStateException("Unmapped goal detail: " + detail);
                }

                NormalizedEvent goal = new NormalizedEvent(
                        providerKey(),
                        eventKey.with(EventType.GOAL),
                        fixtureId, externalPlayerId, externalTeamId, playerName,
                        EventType.GOAL, minute, null);

                yield assistId.isNull() || assistId.isMissingNode()
                        ? Stream.of(goal)
                        : Stream.of(goal, new NormalizedEvent(
                                providerKey(),
                                eventKey.with(EventType.ASSIST),
                                fixtureId, externalAssistId, externalTeamId, assistName,
                                EventType.ASSIST, minute, null));
            }

            // 카드: detail이 곧 우리 종류다. 경고 누적 퇴장은 옐로·레드 두 건 그대로 온다.
            case "Card" -> {
                EventType cardType = switch (detail) {
                    case "Yellow Card" -> EventType.YELLOW_CARD;
                    case "Red Card" -> EventType.RED_CARD;
                    default -> throw new IllegalStateException("Unmapped card detail: " + detail);
                };
                yield Stream.of(new NormalizedEvent(providerKey(), eventKey.with(cardType),
                        fixtureId, externalPlayerId, externalTeamId, playerName, cardType, minute, null));
            }

            // 교체: player가 나간 선수, assist가 들어온 선수. 항상 2건으로 갈라진다.
            case "subst" -> Stream.of(
                    new NormalizedEvent(providerKey(), eventKey.with(EventType.SUB_OUT),
                            fixtureId, externalPlayerId, externalTeamId, playerName, EventType.SUB_OUT, minute, null),
                    new NormalizedEvent(providerKey(), eventKey.with(EventType.SUB_IN),
                            fixtureId, externalAssistId, externalTeamId, assistName, EventType.SUB_IN, minute, null));

            /*
                VAR: 취소 detail만 정정 후보로 만든다.
                supersedesExternalEventId는 이전 이벤트와 비교한 뒤 채운다.
             */
            case "Var" -> detail.endsWith("cancelled")
                    ? Stream.of(new NormalizedEvent(
                            providerKey(), eventKey.with(EventType.VAR_CANCEL),
                            fixtureId, externalPlayerId, externalTeamId, playerName,
                            EventType.VAR_CANCEL, minute, null))
                    : Stream.empty();

            // 매핑이 없는 종류는 조용히 버리지 않고 실패시킨다.
            default -> throw new IllegalStateException("Unmapped event type: " + type);
        };
    }

    /**
     * 현재 API 스냅샷과 DB의 이전 활성 이벤트를 비교해 새로 저장할 이벤트를 확정한다.
     * <p>
     * 단순 추가뿐 아니라 카드 종류 정정과 VAR 취소가 사라진 원본 이벤트를 정확히
     * 가리키도록 {@code supersedesExternalEventId}도 이 단계에서 연결한다.
     *
     * @param normalizedEventListMap 현재 API 응답의 이벤트 Map
     * @param prevEventListMap 기존에 저장된 활성 이벤트 Map
     * @return 신규 이벤트와 정정·취소 이벤트 목록
     */
    private List<NormalizedEvent> resolveNewEventList(
            Map<String, NormalizedEvent> normalizedEventListMap,
            Map<String, NormalizedEvent> prevEventListMap) {

        // 추가된 이벤트들을 담아둔다.
        List<NormalizedEvent> newEventList = normalizedEventListMap.values().stream()
                .filter(event -> !prevEventListMap.containsKey(event.externalEventId()))
                .toList();

        if (newEventList.isEmpty()) {
            return List.of();
        }

        // 사라진 이벤트를 한 번 구한 뒤 카드 정정과 VAR 취소에서 각각 필요한 키로 묶는다.
        List<NormalizedEvent> missingEventList = prevEventListMap.values().stream()
                .filter(event -> !normalizedEventListMap.containsKey(event.externalEventId()))
                .toList();

        // (선수, 카드 종류, 분) → 이번 응답에서 사라진 카드 이벤트들.
        Map<CardCorrectionKey, List<NormalizedEvent>> missingCardEventMap = missingEventList.stream()
                .filter(event -> event.eventType() == EventType.YELLOW_CARD
                        || event.eventType() == EventType.RED_CARD)
                .collect(Collectors.groupingBy(event -> new CardCorrectionKey(
                        event.externalPlayerId(), event.eventType(), event.minute())));

        // 이벤트 종류 → 이번 응답에서 사라진 이벤트들. VAR 취소 대상을 찾을 때 쓴다.
        Map<EventType, List<NormalizedEvent>> missingEventTypeMap = missingEventList.stream()
                .collect(Collectors.groupingBy(NormalizedEvent::eventType));

        /*
            같은 선수에게 새 카드가 생기고 1분 안의 반대 카드가 사라진 경우만 카드 정정으로 본다.
            사라진 카드 후보가 하나일 때만 새 카드의 supersedesExternalEventId에 연결한다.
         */
        newEventList = newEventList.stream()
                .map(event -> {

                    // 일단 반대의 경우부터 정의
                    EventType previousEventType = switch (event.eventType()) {
                        case RED_CARD -> EventType.YELLOW_CARD;
                        case YELLOW_CARD -> EventType.RED_CARD;
                        default -> null;
                    };

                    if (previousEventType == null) {
                        return event;
                    }

                    // 새 카드의 앞뒤 1분 안에서 사라진 반대 종류 카드 후보(예: 옐로가 레드로 정정).
                    List<NormalizedEvent> previousEventList = Stream.of(
                            event.minute() - 1, event.minute(), event.minute() + 1)
                            .flatMap(minute -> missingCardEventMap.getOrDefault(
                                    new CardCorrectionKey(event.externalPlayerId(), previousEventType, minute),
                                    List.of()).stream())
                            .toList();
                    if (previousEventList.size() != 1) {
                        return event;
                    }

                    NormalizedEvent previousEvent = previousEventList.getFirst();
                    return new NormalizedEvent(
                            event.provider(), event.externalEventId(), event.fixtureId(),
                            event.externalPlayerId(), event.externalTeamId(), event.playerName(),
                            event.eventType(), event.minute(), previousEvent.externalEventId());
                })
                .toList();

        // 카드 정정에 이미 사용된 이벤트는 뒤의 VAR 취소 대상에서 제외한다.
        Set<String> cardSupersededEventIdSet = newEventList.stream()
                .map(NormalizedEvent::supersedesExternalEventId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        /*
            VAR 취소 대상은 detail이 가리키는 종류에서 카드 정정에 쓰이지 않은 이벤트 하나여야 한다.
            골과 같은 원본에서 갈라진 도움이 사라졌다면 도움 선수의 취소 이벤트도 함께 만든다.
         */
        return newEventList.stream()
                .flatMap(event -> {
                    if (event.eventType() != EventType.VAR_CANCEL) {
                        return Stream.of(event);
                    }

                    // VAR의 선수 번호 대신 detail이 가리키는 종류로 사라진 이벤트를 찾는다.
                    EventType cancelledEventType = switch (EventKey.detailOf(event.externalEventId())) {
                        case "Goal cancelled" -> EventType.GOAL;
                        case "Red card cancelled" -> EventType.RED_CARD;
                        default -> null;
                    };
                    if (cancelledEventType == null) {
                        return Stream.empty();
                    }

                    List<NormalizedEvent> previousEventList = missingEventTypeMap.getOrDefault(
                                    cancelledEventType, List.of())
                            .stream()
                            .filter(previousEvent ->
                                    !cardSupersededEventIdSet.contains(previousEvent.externalEventId()))
                            .toList();

                    // 취소 대상이 하나로 확정되지 않으면 잘못 연결하지 않고 버린다.
                    if (previousEventList.size() != 1) {
                        return Stream.empty();
                    }

                    NormalizedEvent previousEvent = previousEventList.getFirst();
                    NormalizedEvent cancelEvent = new NormalizedEvent(
                            event.provider(), event.externalEventId(), event.fixtureId(),
                            previousEvent.externalPlayerId(), previousEvent.externalTeamId(), previousEvent.playerName(),
                            event.eventType(), event.minute(),
                            previousEvent.externalEventId());

                    // 남은 대상이 레드면 기존 레드 하나만 취소한다.
                    if (cancelledEventType == EventType.RED_CARD) {
                        return Stream.of(cancelEvent);
                    }

                    // 남은 대상이 골이면 득점자의 골을 취소한 후에 나머지를 처리한다. (cancelEvent 그대로 감)

                    // 골 키의 마지막 종류만 ASSIST로 바꿔 같은 원본에서 갈라진 도움을 찾는다.
                    String previousAssistEventId = previousEvent.externalEventId()
                            .substring(0, previousEvent.externalEventId().lastIndexOf('|') + 1)
                            + EventType.ASSIST;
                    NormalizedEvent previousAssist = prevEventListMap.get(previousAssistEventId);
                    if (previousAssist == null
                            || normalizedEventListMap.containsKey(previousAssistEventId)) {
                        return Stream.of(cancelEvent);
                    }

                    /*
                        도움도 사라졌다면 도움 선수의 취소 이벤트를 별도로 만든다.
                        같은 VAR 원본에서 두 행이 나오므로 키 끝에 |ASSIST를 붙여 UNIQUE 충돌을 피한다.
                     */
                    NormalizedEvent assistCancel = new NormalizedEvent(
                            event.provider(), event.externalEventId() + "|" + EventType.ASSIST,
                            event.fixtureId(), previousAssist.externalPlayerId(), previousAssist.externalTeamId(),
                            previousAssist.playerName(),
                            event.eventType(), event.minute(),
                            previousAssist.externalEventId());
                    return Stream.of(cancelEvent, assistCancel);
                })
                .toList();
    }

    /**
     * 합성 키 재료 (§8.4) — 자리가 아니라 이름으로 구분한다.
     * <p>
     * 갈라진 두 행은 이 재료가 전부 같고 종류만 다르므로, 종류는 {@link #with}가 마지막에 붙인다.
     * 저장되는 값이라 형식을 이 한 곳에만 둔다 — 자동 생성 {@code toString()}은 필드 이름이나
     * record 이름이 바뀌면 값도 같이 바뀌어서 쓰지 않는다.
     */
    private record EventKey(long fixtureId, int minute, String extra, Long teamId,
                            Long externalPlayerId, String type, String detail, Long externalAssistId) {

        /** {@link #with} 키를 {@code |}로 나눴을 때 {@code detail}이 놓인 자리(0부터). 키 조각 순서를 바꾸면 함께 바꿔야 한다. */
        private static final int DETAIL_INDEX = 6;

        /**
         * 같은 외부 원본에서 갈라진 FootballStock 이벤트 종류를 마지막 키 조각으로 붙인다.
         *
         * @param eventType 합성 키로 구분할 내부 이벤트 종류
         * @return DB에 외부 이벤트 ID로 저장할 결정적 합성 키
         */
        String with(EventType eventType) {
            return String.join("|",
                    String.valueOf(fixtureId),
                    String.valueOf(minute),
                    extra,
                    String.valueOf(teamId),
                    String.valueOf(externalPlayerId),
                    type,
                    detail,
                    String.valueOf(externalAssistId),
                    eventType.name());
        }

        /**
         * 저장된 합성 외부 이벤트 키에서 VAR 취소 판정에 필요한 API detail을 꺼낸다.
         *
         * @param externalEventId 이전에 {@link #with(EventType)}로 만든 합성 키
         * @return 원본 API 이벤트의 detail 문자열
         */
        static String detailOf(String externalEventId) {
            return externalEventId.split("\\|", -1)[DETAIL_INDEX];
        }
    }

    /** 카드 정정 후보를 선수·카드 종류·경기 분으로 찾기 위한 내부 그룹 키. */
    private record CardCorrectionKey(Long externalPlayerId, EventType eventType, Integer minute) {
    }
}
