package com.dfkef.footballstock.bot.dto;

import com.dfkef.footballstock.feed.domain.EventType;
import java.time.Instant;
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
     * @param assetMap 봇 ID별 취소 후 가용 현금·재고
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

    }

    /**
     * 봇의 기존 주문을 취소한 직후와 같은 가용 자산.
     * <p>
     * 잠금분을 합친 값({@code balance + lockedBalance}, {@code quantity + lockedQuantity})이다.
     * {@code BotEngine}이 평가 전에 봇의 활성 주문을 모두 취소하므로 취소 뒤 가용 자산과 같아진다.
     *
     * @param balanceUnit 가용 현금(unit)
     * @param quantity 담당 선수의 가용 수량(주)
     */
    public record AssetSnapshot(long balanceUnit, long quantity) {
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
     * <b>쓰는 곳</b> — {@code BotContextFactory}의 메모리 평점 Map 키이자 봇별 "이미 본 평점" 기록.
     *
     * @param fixtureId 내부 경기 ID
     * @param externalPlayerId 외부 선수 번호
     * @param ratingSnapshotId provider가 정한 평점 스냅샷 ID
     */
    public record RatingKey(long fixtureId, long externalPlayerId, String ratingSnapshotId) {
    }

    /**
     * 특정 시점에 provider가 수신한 선수 팀과 평점.
     * <p>
     * <b>만드는 곳</b> — {@code BotContextFactory.updateRating}(provider가 공급한 평점). DB에 저장하지 않는 메모리 값이다.
     *
     * @param externalTeamId 해당 시점의 외부 팀 번호
     * @param ratingMilli 선수 평점 × 1,000. 미산출이면 {@code null}
     * @param receivedAt provider가 스냅샷을 받은 시각
     */
    public record RatingSnapshot(Long externalTeamId, Integer ratingMilli, Instant receivedAt) {
    }
}
