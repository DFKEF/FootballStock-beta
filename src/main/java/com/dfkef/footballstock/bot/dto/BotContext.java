package com.dfkef.footballstock.bot.dto;

import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * 봇 하나가 보는 세계의 스냅샷.
 * <p>
 * TODO 5단계: 시장 스냅샷(최근 체결가·호가)·보유·잔액 필드를 확정할 것.
 * <b>{@code MarketMakerStrategy}를 쓰기 전에 먼저 확정해야 한다</b> — 그 전략이
 * 요구하는 최소 입력은 다음과 같다 (BOT-DESIGN §2.4):
 * <ul>
 *   <li>대상 선수 ID
 *   <li>기준가 = 최근 체결가, 없으면 상장가
 *   <li>취소 후 가용 현금과 같은 총 현금 ({@code balance + lockedBalance})
 *   <li>취소 후 가용 재고와 같은 총 재고 ({@code quantity + lockedQuantity})
 *   <li>{@code bot_config.params} — halfSpread·quoteSize·targetInventory 등
 * </ul>
 * 가용 현금·재고가 필요한 이유는 수량 클램프다 — 자산을 넘는 호가를 내면
 * 체결 시점에 잔액 부족으로 실패하므로, 낼 수 있는 만큼만 낸다 (D44).
 * <p>
 * <b>만드는 곳</b> — {@code BotContextFactory.create}(틱 공통 스냅샷에서 이 봇의 반응 지연·지터를 통과한 입력만 골라서).
 * <b>쓰는 곳</b> — 각 {@code BotStrategy.evaluate}. 전략은 이 값만 읽고 DB나 시계를 직접 보지 않는다.
 *
 * @param botMemberId    이 컨텍스트를 받는 봇의 회원 ID
 * @param playerId       이 봇이 담당하는 선수 ID
 * @param referencePricePt 최근 체결가, 체결이 없으면 상장가(pt)
 * @param referencePriceHistoryPt 틱마다 기록한 기준가 이력. 오래된 값부터 현재 틱까지
 *                                정렬되며 마지막 값은 현재 기준가와 같다
 * @param listingPricePt 담당 선수의 상장가(pt). 공정가 = 상장가 × E[s]
 * @param esRelativeMilli 이 봇의 상대 기대치 E[s] × 1,000. α가 없는 전략은 null
 * @param availableBalanceUnit 예약되지 않아 새 매수 주문에 사용할 수 있는 잔액(unit)
 * @param availableQuantity 예약되지 않아 새 매도 주문에 사용할 수 있는 수량
 * @param feeRateBp      주문 접수 시점에 적용될 수수료율(basis point). 매수 예산이
 *                       원금 + 올림수수료를 넘지 않게 수량을 정할 때 쓴다
 * @param params         {@code bot_config.params}를 파싱한 전략 파라미터
 * @param externalPlayerId 담당 선수의 외부 선수 ID. 외부 매핑이 없으면 {@code null}
 * @param externalTeamId 담당 선수의 경기 당시 외부 팀 ID. 경기 정보가 없으면 {@code null}
 * @param ratingMilli    담당 선수의 라이브 평점 × 1,000. 아직 없으면 {@code null}
 * @param buyWatermarkMilli 현재 Context 생성 직전까지 노출된 매수 평점 상한
 * @param sellWatermarkMilli 현재 Context 생성 직전까지 노출된 매도 평점 하한
 * @param visibleEvents  이 봇에게 보이는 이벤트. D31의 핵심 — 이미
 *                       {@code receivedAt <= now - reactionLatency} 필터를 통과한
 *                       것만 담겨 있고, 봇 구현체는 이 필터의 존재 자체를 모른다
 */
public record BotContext(
        long botMemberId,
        long playerId,
        long referencePricePt,
        List<Long> referencePriceHistoryPt,
        long listingPricePt,
        Long esRelativeMilli,
        long availableBalanceUnit,
        long availableQuantity,
        int feeRateBp,
        JsonNode params,
        Long externalPlayerId,
        Long externalTeamId,
        Integer ratingMilli,
        int buyWatermarkMilli,
        int sellWatermarkMilli,
        List<BotVisibleEvent> visibleEvents
) {
}
