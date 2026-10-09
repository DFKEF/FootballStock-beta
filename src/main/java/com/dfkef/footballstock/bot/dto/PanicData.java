package com.dfkef.footballstock.bot.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.dfkef.footballstock.feed.domain.EventType;
import java.time.Instant;
import java.util.List;

/**
 * 패닉의 경기별 관측 상태와 평점·사건 주문 근거를 저장하는 record 묶음.
 * <p>
 * <b>만드는 곳</b> — {@code BotContextFactory.create}({@link Input}·{@link EventBasis}), {@code PanicStrategy}({@link State}·{@link Basis}).
 * <b>저장하는 곳</b> — {@code PanicBotState}(상태), {@code BotOrderSignal.signalDataJson}(근거).
 */
public final class PanicData {
    private PanicData() {
    }

    /**
     * 봇·경기별 평점 밸브 상태. {@code PanicBotState}에 그대로 저장·복구된다.
     *
     * @param fixtureId 내부 경기 ID
     * @param baselineSeen 첫 유효 평점 관측 여부
     * @param lastRatingMilli 마지막 실제 유효 평점(×1,000)
     * @param buyRatingUpperBoundMilli 이미 사용한 매수 상한(×1,000)
     * @param sellRatingLowerBoundMilli 이미 사용한 매도 하한(×1,000)
     * @param externalTeamId 경기 당시 팀 ID
     */
    public record State(
            long fixtureId,
            boolean baselineSeen,
            Integer lastRatingMilli,
            @JsonProperty("buyWatermarkMilli") int buyRatingUpperBoundMilli,
            @JsonProperty("sellWatermarkMilli") int sellRatingLowerBoundMilli,
            Long externalTeamId
    ) {
    }

    /**
     * Factory가 사건을 평탄화하고 전략·BotDecisionService가 공동 주문 근거로 저장한다.
     * <p>
     * 저장된 근거와 현재 사건을 비교해 정정(득점자 변경·취소 등)으로 뜻이 바뀌었으면 주문을 무효화한다
     * ({@code PanicStrategy.eventBasisStillValid}).
     *
     * @param eventId 공통 저장 경로의 사건 ID
     * @param fixtureId 내부 경기 ID. 경기 없는 뉴스는 null
     * @param eventType 현재 사건 종류
     * @param externalPlayerId 외부 선수 ID
     * @param externalTeamId 사건 당시 외부 팀 ID
     * @param supersededEventType 정정된 원본 종류. 정정이 아니면 null
     * @param supersededExternalPlayerId 정정된 원본의 외부 선수 ID
     * @param minute 경기 경과 분. 알 수 없으면 null
     * @param supersedesEventId 정정 계보에서 대체된 사건 ID
     */
    public record EventBasis(
            long eventId,
            Long fixtureId,
            EventType eventType,
            Long externalPlayerId,
            Long externalTeamId,
            EventType supersededEventType,
            Long supersededExternalPlayerId,
            Integer minute,
            Long supersedesEventId
    ) {
        /** 정정 정보·분·정정 계보 없이 만드는 보조 생성자. 빠진 값은 비교에서 "모름"으로 건너뛴다. */
        public EventBasis(long eventId, Long fixtureId, EventType eventType,
                          Long externalPlayerId, Long externalTeamId) {
            this(eventId, fixtureId, eventType, externalPlayerId, externalTeamId, null, null, null, null);
        }

        /** 분·정정 계보 없이 정정 원본 정보까지만 받는 보조 생성자. */
        public EventBasis(long eventId, Long fixtureId, EventType eventType,
                          Long externalPlayerId, Long externalTeamId,
                          EventType supersededEventType, Long supersededExternalPlayerId) {
            this(eventId, fixtureId, eventType, externalPlayerId, externalTeamId,
                    supersededEventType, supersededExternalPlayerId, null, null);
        }
    }

    /**
     * 주문 하나를 만든 원래 근거. 평점 근거와 사건 근거 중 하나만 채워진다.
     *
     * @param fixtureId 평점 또는 경기 사건의 경기 ID. 경기 없는 뉴스면 null
     * @param ratingSnapshotId 평점 근거 자연키. 이벤트 주문이면 null
     * @param ratingMilli 주문을 생성한 평점(×1,000). 이벤트 주문이면 null
     * @param events 하나의 주문을 생성한 공동 사건 목록. 평점 주문이면 빈 목록
     */
    public record Basis(
            Long fixtureId,
            String ratingSnapshotId,
            Integer ratingMilli,
            List<EventBasis> events
    ) {
        public Basis {
            events = List.copyOf(events);
        }
    }

    /**
     * Factory가 DB 조회를 끝낸 뒤 패닉 전략에 넘기는 불변 입력. 전략은 DB·시계를 직접 읽지 않는다.
     *
     * @param now 판단 시각
     * @param fixtureId 이번에 노출한 평점의 경기 ID
     *
     * @param ratingSnapshotId 이번 평점 자연키
     * @param state 경기별 저장 상태
     * @param signals 기존 주문 근거·실제 주문 상태
     * @param activeEvents 정정 말단 사건. 기존 공동 근거 검증에 사용하며 새 입력과 구분한다
     * @param observations 이번 틱에 노출된 입력의 관측 확정 대상
     * @param allowNewOrders 신규 주문 판단 허용 여부. 비참여 틱에도 무효화는 수행한다
     */
    public record Input(
            Instant now,
            Long fixtureId,
            String ratingSnapshotId,
            State state,
            List<BotDecisionData.SignalSnapshot> signals,
            List<EventBasis> activeEvents,
            List<BotDecisionData.Observation> observations,
            boolean allowNewOrders
    ) {
        /** 새 관측을 소비하지 않고 기존 근거만 검증하는 입력을 만든다. */
        public Input forValidation() {
            return new Input(now, fixtureId, null, state, signals, activeEvents, List.of(), false);
        }
    }
}
