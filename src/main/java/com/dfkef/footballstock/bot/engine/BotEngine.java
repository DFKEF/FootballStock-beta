package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.market.service.OrderService;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 봇 엔진 — §7.1b 스레드 모델을 따른다.
 * <p>
 * {@code @Scheduled}(관리형 스레드 풀) 하나가 봇을 "순차 순회"한다 — 봇마다
 * 별도 스레드를 띄우거나 {@code sleep}하지 않는다. 반응 지연은 스레드가 아니라
 * {@link BotContextFactory}의 데이터 필터로 구현한다 (D31).
 * <p>
 * 주문 위생 규칙: cancel-replace 방식(<b>취소가 항상 먼저</b>, {@link #tick()} 참조),
 * TTL 60초, 선수·방향별 활성 주문은 3건 이하로 유지한다 — 지키지 않으면 예약
 * 자산이 무한히 잠긴다.
 */
@Component
@RequiredArgsConstructor
public class BotEngine {

    private final BotConfigRepository botConfigRepository;
    private final BotContextFactory botContextFactory;
    private final OrderService orderService;
    private final Clock clock;

    /**
     * 활성 봇을 한 바퀴 순회하며 각자 주문을 재평가한다.
     * <p>
     * TODO 5단계: {@code @Scheduled(fixedDelay = ...)} + {@code @EnableScheduling}으로
     * 등록하고, 틱 위상 지터 2~5초를 적용할 것 (D31). 절차:
     * <pre>{@code
     * sharedSnapshot = botContextFactory.loadTickSnapshot(activeBots);
     * for (bot : activeBots) {           // bot_intensity=OFF 선수는 스킵 (D10)
     *     // ① 취소가 먼저다 — 순서가 뒤집히면 호가가 깜빡인다 (아래 설명)
     *     이 봇·이 선수의 활성 주문 전부 cancel → 예약 자산 해제
     *     // ② 취소 후 가용 자산과 같은 총자산이 담긴 공통 스냅샷에서 컨텍스트를 만든다
     *     ctx = botContextFactory.create(bot, sharedSnapshot);
     *     intents = bot.strategy.evaluate(ctx);
     *     // ③ 유저와 같은 경로를 탄다 (D9)
     *     orderService.placeOrder(bot.memberId, ...);
     * }
     * }</pre>
     * <b>cancel이 evaluate보다 먼저여야 하는 이유</b> — 수량 클램프(D44)가 가용
     * 자산(예약 제외)을 기준으로 계산하기 때문이다. 취소를 나중에 하면 직전 틱의
     * 자기 주문이 자산을 잡고 있어 이번 틱은 수량 0으로 계산되고, 그 뒤 취소가
     * 일어나 호가가 사라진다. 다음 틱엔 자산이 풀려 다시 주문이 나가므로
     * <b>호가가 틱마다 나타났다 사라지는 진동</b>이 생긴다. "cancel-replace"라는
     * 이름 그대로 취소가 앞이다.
     */
    public void tick() {
        throw new UnsupportedOperationException("TODO 5단계");
    }
}
