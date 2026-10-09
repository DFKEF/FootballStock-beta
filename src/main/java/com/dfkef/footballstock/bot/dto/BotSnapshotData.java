package com.dfkef.footballstock.bot.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.dfkef.footballstock.feed.domain.EventType;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code BotContextFactory}가 틱 공통 스냅샷을 만들 때 쓰는 record 묶음. 인스턴스를 만들지 않는 이름공간 클래스다.
 * <p>
 * {@code BotContextFactory.loadTickSnapshot}이 틱마다 한 번 {@link TickSnapshot}을 만들고,
 * {@code BotEngine}이 그것을 봇마다 {@code BotContextFactory.create}에 넘긴다. 봇 수만큼 DB를 다시 읽지 않기 위한 구조다.
 */
public final class BotSnapshotData {
    private BotSnapshotData() {
    }

    /**
     * 같은 선수와 학습률을 사용하는 VALUE 봇이 공유하는 기대치 계산 키.
     * <p>
     * <b>쓰는 곳</b> — {@code BotContextFactory}가 VALUE 봇의 E[s]를 선수·α 조합마다 한 번만 계산할 때 쓰는 Map 키.
     *
     * @param playerId 내부 선수 ID
     * @param alphaBp 경기 관측값 반영률(BP)
     */
    public record PlayerAlphaKey(long playerId, int alphaBp) {
    }

    /**
     * 한 번의 봇 엔진 틱에서 모든 활성 봇이 공유하는 불변 입력.
     * <p>
     * <b>만드는 곳</b> — {@code BotContextFactory.loadTickSnapshot}.
     * <b>쓰는 곳</b> — {@code BotEngine.tick}(재고 0 은퇴 판정), {@code BotContextFactory.create}.
     *
     * @param now 반응 지연 판정에 공통으로 사용할 틱 시각
     * @param assetMap 봇 ID별 총 현금·재고와 예약분
     * @param referencePriceMap 선수별 현재 기준가
     * @param referencePriceHistoryMap 선수별 최근 틱 기준가 이력
     * @param listingPriceMap 선수별 상장가
     * @param activeEventList 정정으로 무효화되지 않은 경기 이벤트와 뉴스
     * @param esRelativeMilliMap 선수·학습률별 상대 기대치
     * @param ratingMap 아직 보존 중인 경기·선수별 평점 스냅샷
     * @param feeRateBp 주문 수량 계산에 사용할 현재 수수료율(BP)
     */
    public record TickSnapshot(
            Instant now,
            Map<Long, AssetSnapshot> assetMap,
            Map<Long, Long> referencePriceMap,
            Map<Long, List<Long>> referencePriceHistoryMap,
            Map<Long, Long> listingPriceMap,
            List<EventSnapshot> activeEventList,
            Map<PlayerAlphaKey, Long> esRelativeMilliMap,
            Map<RatingKey, RatingSnapshot> ratingMap,
            int feeRateBp
    ) {
        /** 선수 락 아래 갱신한 시각·자산·기준가로 해당 봇의 주문 판단용 스냅샷을 만든다. */
        public TickSnapshot forOrderDecision(Instant now, long botId, AssetSnapshot asset,
                                              long playerId, long referencePricePt) {
            Map<Long, Long> prices = new HashMap<>(referencePriceMap);
            prices.put(playerId, referencePricePt);
            return new TickSnapshot(now, Map.of(botId, asset), Map.copyOf(prices),
                    referencePriceHistoryMap, listingPriceMap, activeEventList,
                    esRelativeMilliMap, ratingMap, feeRateBp);
        }
    }

    /**
     * 봇의 총 현금·보유량과 기존 주문의 예약 자산.
     * <p>
     * 잠금분을 합친 값({@code balance + lockedBalance}, {@code quantity + lockedQuantity})이다.
     * 총보유량은 은퇴 판정에 사용하고, 예약분을 제외한 가용 자산은 신규 주문 판단에 사용한다.
     *
     * @param balanceUnit 예약분을 포함한 총 현금(unit)
     * @param quantity 예약분을 포함한 담당 선수의 총보유량(주)
     * @param lockedBalanceUnit 매수 주문에 예약된 현금(unit)
     * @param lockedQuantity 매도 주문에 예약된 수량(주)
     */
    public record AssetSnapshot(long balanceUnit, long quantity, long lockedBalanceUnit, long lockedQuantity) {
        /** 예약 자산이 없는 스냅샷을 만든다. */
        public AssetSnapshot(long balanceUnit, long quantity) {
            this(balanceUnit, quantity, 0L, 0L);
        }

        /** 신규 매수 주문에 사용할 수 있는 현금(unit). */
        public long availableBalanceUnit() {
            return Math.subtractExact(balanceUnit, lockedBalanceUnit);
        }

        /** 신규 매도 주문에 사용할 수 있는 수량(주). */
        public long availableQuantity() {
            return Math.subtractExact(quantity, lockedQuantity);
        }
    }

    /**
     * DB 연관관계를 제거해 한 틱 동안 공유하는 이벤트 값.
     * <p>
     * <b>만드는 곳</b> — {@code BotContextFactory.toEventSnapshot}(정정되지 않은 {@code PlayerMatchEvent}를 값으로 평탄화).
     *
     * @param eventId 내부 이벤트 ID
     * @param fixtureId 내부 경기 ID. 뉴스면 {@code null}
     * @param playerId 연결된 내부 선수 ID. 미상장 선수면 {@code null}
     * @param eventType 현재 이벤트 종류
     * @param externalPlayerId 원본 외부 선수 번호
     * @param externalTeamId 원본 외부 팀 번호
     * @param supersededEventType 정정이 무효화한 원본 종류
     * @param supersededExternalPlayerId 정정이 무효화한 원본 선수 번호
     * @param minute 경기 사건이 발생한 경기 분. 뉴스면 {@code null}
     * @param provider 사건을 수신한 공급자
     * @param receivedAt 서버가 이벤트를 받은 시각
     */
    public record EventSnapshot(
            long eventId,
            Long fixtureId,
            Long playerId,
            EventType eventType,
            Long externalPlayerId,
            Long externalTeamId,
            EventType supersededEventType,
            Long supersededExternalPlayerId,
            Integer minute,
            String provider,
            Instant receivedAt
    ) {
        /** {@code minute}·{@code provider} 없이 만드는 보조 생성자. 운영 코드는 11개 인자 기본 생성자만 쓴다. */
        public EventSnapshot(
                long eventId,
                Long fixtureId,
                Long playerId,
                EventType eventType,
                Long externalPlayerId,
                Long externalTeamId,
                EventType supersededEventType,
                Long supersededExternalPlayerId,
                Instant receivedAt
        ) {
            this(eventId, fixtureId, playerId, eventType, externalPlayerId, externalTeamId,
                    supersededEventType, supersededExternalPlayerId, null, null, receivedAt);
        }

        /** {@code provider} 없이 만드는 보조 생성자. 운영 코드는 11개 인자 기본 생성자만 쓴다. */
        public EventSnapshot(
                long eventId,
                Long fixtureId,
                Long playerId,
                EventType eventType,
                Long externalPlayerId,
                Long externalTeamId,
                EventType supersededEventType,
                Long supersededExternalPlayerId,
                Integer minute,
                Instant receivedAt
        ) {
            this(eventId, fixtureId, playerId, eventType, externalPlayerId, externalTeamId,
                    supersededEventType, supersededExternalPlayerId, minute, null, receivedAt);
        }
    }

    /**
     * 같은 평점 입력을 한 번만 노출하기 위한 자연키.
     * <p>
     * <b>쓰는 곳</b> — {@code BotInputLifecycle}의 메모리 평점 Map 키이자 봇별 "이미 본 평점" 기록.
     *
     * @param fixtureId 내부 경기 ID
     * @param externalPlayerId 외부 선수 번호
     * @param ratingSnapshotId provider가 정한 평점 스냅샷 ID
     */
    public record RatingKey(long fixtureId, long externalPlayerId, String ratingSnapshotId) {
        /** DB 관측과 메모리 정리가 함께 사용하는 경기·선수·스냅샷 식별자. */
        public String observationKey() {
            return fixtureId + ":" + externalPlayerId + ":" + ratingSnapshotId;
        }
    }

    /**
     * 특정 시점에 provider가 수신한 선수 팀과 평점.
     * <p>
     * <b>만드는 곳</b> — {@code BotInputLifecycle.updateRating}(provider가 공급한 평점). DB에 저장하지 않는 메모리 값이다.
     *
     * @param externalTeamId 해당 시점의 외부 팀 번호
     * @param ratingMilli 선수 평점 × 1,000. 미산출이면 {@code null}
     * @param receivedAt provider가 스냅샷을 받은 시각
     */
    public record RatingSnapshot(Long externalTeamId, Integer ratingMilli, Instant receivedAt) {
    }

    /**
     * 선수·α 조합의 E[s] 계산 입력 — 상장 시점 E[S]₀(×1,000)와 뉴스 계수.
     * Factory가 파라미터에서 만들고 Calculator의 이력 계산에서 사용한다.
     * @param es0BaselineMilli 상장 기대 스탯 점수 ×1,000
     * @param newsFactorMilli 부상·출전 정지·복귀 계수 묶음
     */
    public record ExpectationInput(long es0BaselineMilli, NewsFactorMilli newsFactorMilli) {
    }

    /**
     * VALUE 봇의 뉴스 계수(×1,000). 900이면 E[s]에 0.9를 곱한다. 0 이하는 거절한다.
     * Factory가 params를 읽어 만들고 Calculator가 뉴스 종류별로 사용한다.
     * @param injury 부상 계수 ×1,000
     * @param suspension 출전 정지 계수 ×1,000
     * @param returned 복귀 계수 ×1,000
     */
    public record NewsFactorMilli(long injury, long suspension, long returned) {
        public NewsFactorMilli {
            if (injury <= 0 || suspension <= 0 || returned <= 0) {
                throw new IllegalArgumentException("news factors must be positive");
            }
        }

        public long forEvent(EventType eventType) {
            return switch (eventType) {
                case INJURY -> injury;
                case SUSPENSION -> suspension;
                case RETURN -> returned;
                default -> throw new IllegalArgumentException("unsupported E[s] news type: " + eventType);
            };
        }
    }

    /**
     * E[s] fold에 넣을 사건 하나 — 정산 경기(관측값)나 뉴스(종류).
     * Calculator가 값 입력에서 만들고 시간순 기대치 계산에 사용한다.
     * @param occurredAt 경기 시작 또는 뉴스 수신 시각
     * @param isMatch 정산 경기 여부
     * @param id 정산 또는 뉴스 ID. 같은 종류·시각의 정렬 기준
     * @param observedSMilli 경기 관측값 ×1,000. 뉴스면 null
     * @param eventType 뉴스 종류. 경기면 null
     */
    public record ExpectationHistory(
            Instant occurredAt,
            boolean isMatch,
            long id,
            Long observedSMilli,
            EventType eventType
    ) {
        public static ExpectationHistory match(Instant occurredAt, long id, long observedSMilli) {
            return new ExpectationHistory(occurredAt, true, id, observedSMilli, null);
        }

        public static ExpectationHistory news(Instant occurredAt, long id, EventType eventType) {
            return new ExpectationHistory(occurredAt, false, id, null, eventType);
        }
    }

    /**
     * 봇·담당 선수 재고 조회 키. Factory의 일괄 보유량 조회 결과를 묶는다.
     * @param botId 봇 회원 ID
     * @param playerId 내부 선수 ID
     */
    public record BotPlayerKey(long botId, long playerId) {
    }

    /**
     * 워터마크는 경기 단위 상태다 — 새 경기 = 새 키 = 자동 초기화 (BOT-DESIGN §2.3).
     * Lifecycle의 기존 메모리 관측에서 생성·사용한다. 영속 판단 상태와 별개다.
     * @param botId 봇 회원 ID
     * @param fixtureId 내부 경기 ID
     */
    public record WatermarkKey(long botId, long fixtureId) {
    }

    /**
     * 봇이 마지막으로 본 평점의 경기와 그때 담당 선수의 팀 번호. {@code PanicStrategy}의 상대 팀 골 판정에 쓰인다.
     * Lifecycle이 보관하고 Factory가 새 평점 없는 Context에도 전달한다.
     * @param fixtureId 내부 경기 ID
     * @param externalTeamId 평점 당시 외부 팀 번호. 미확인이면 null
     */
    public record FixtureTeamContext(long fixtureId, Long externalTeamId) {
    }

    /**
     * provider가 달라도 같은 경기 사건인지 가르는 키 — 경기·분·종류·선수와 정정 대상.
     * Factory의 영속 관측 조회와 Lifecycle의 메모리 관측에서 같은 식별 기준을 사용한다.
     * @param fixtureId 내부 경기 ID
     * @param minute 경기 경과 분. 미확인이면 null
     * @param eventType 사건 종류
     * @param externalPlayerId 외부 선수 번호
     * @param supersededEventType 정정 대상 원본 종류
     * @param supersededExternalPlayerId 정정 대상 원본 선수 번호
     */
    public record EventIncidentKey(
            long fixtureId,
            Integer minute,
            EventType eventType,
            Long externalPlayerId,
            EventType supersededEventType,
            Long supersededExternalPlayerId
    ) {
        /** 공급자와 무관하게 "같은 사건"을 가리는 키 — 경기·분·종류·선수·정정 원본. */
        public static EventIncidentKey from(EventSnapshot event) {
            return new EventIncidentKey(event.fixtureId(), event.minute(), event.eventType(), event.externalPlayerId(),
                    event.supersededEventType(), event.supersededExternalPlayerId());
        }
    }
    /**
     * 메모리 관측 경로에서 Context에 전달할 평점·경기·팀과 갱신 전 워터마크.
     * BotInputLifecycle.observeRating이 만들고 BotContextFactory.create가 사용한다.
     *
     * @param fixtureTeamContext 마지막으로 노출된 경기·외부 팀 문맥. 미관측이면 null
     * @param ratingMilli 이번에 새로 본 평점 ×1,000. 새 평점이 없으면 null
     * @param buyRatingUpperBoundMilli 매수 판단 기준 ×1,000. 첫 유효 평점은 그 평점으로 시작
     * @param sellRatingLowerBoundMilli 매도 판단 기준 ×1,000. 첫 유효 평점은 그 평점으로 시작
     */
    public record RatingObservation(
            FixtureTeamContext fixtureTeamContext,
            Integer ratingMilli,
            @JsonProperty("buyWatermarkMilli") int buyRatingUpperBoundMilli,
            @JsonProperty("sellWatermarkMilli") int sellRatingLowerBoundMilli
    ) {
    }
    /**
     * Factory의 패닉 조회 결과. panicInput에서 만들고 createForOrderDecision에서 Context를 조립한다.
     *
     * @param input 경기별 저장 상태·근거 검증 자료·관측 대상
     * @param ratingMilli 새 평점 ×1,000. 새 평점이 없으면 null
     * @param externalTeamId 판단 경기의 외부 팀 번호
     * @param buyRatingUpperBoundMilli 저장된 매수 워터마크 ×1,000
     * @param sellRatingLowerBoundMilli 저장된 매도 워터마크 ×1,000
     * @param visibleEvents 이번에 판단할 새 사건
     */
    public record PanicInputSnapshot(
            PanicData.Input input, Integer ratingMilli, Long externalTeamId,
            @JsonProperty("buyWatermarkMilli") int buyRatingUpperBoundMilli,
            @JsonProperty("sellWatermarkMilli") int sellRatingLowerBoundMilli, List<BotVisibleEvent> visibleEvents
    ) {
    }
    /**
     * 정산 경기 조회를 끝낸 뒤 Calculator에 넘기는 값. Factory가 Repository projection에서 만든다.
     * @param kickoffAt 경기 시작 시각. 이력 정렬 기준
     * @param payoutId 정산 기록 ID
     * @param statScoreMilli 확정 스탯 점수 ×1,000
     * @param difficultyWeightMilli 상대 난이도 가중치 ×1,000
     */
    public record SettledExpectationInput(
            Instant kickoffAt, long payoutId, long statScoreMilli, long difficultyWeightMilli
    ) {
    }

    /**
     * 활성 뉴스 조회를 끝낸 뒤 Calculator에 넘기는 값. Factory가 Repository projection에서 만든다.
     * @param receivedAt 뉴스 수신 시각. 이력 정렬 기준
     * @param eventId 뉴스 사건 ID
     * @param eventType 부상·출전 정지·복귀 종류
     */
    public record NewsExpectationInput(Instant receivedAt, long eventId, EventType eventType) {
    }
}
