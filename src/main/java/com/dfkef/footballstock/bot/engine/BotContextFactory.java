package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 봇 하나의 반응 지연 필터를 적용해 {@link BotContext}를 만든다 (D31). */
@Component
@RequiredArgsConstructor
public class BotContextFactory {

    private final PlayerMatchEventRepository eventRepository;
    private final Clock clock;

    /**
     * 봇 컨텍스트를 생성한다.
     * <p>
     * TODO Week 3 (D31):
     * <ul>
     *   <li>반응 지연: {@code receivedAt <= clock.instant() - bot.reactionLatency}인
     *       이벤트만 노출한다
     *   <li>지연·지터는 {@code hash(bot_id, event_id)} 시드로 결정론적이어야 한다 —
     *       {@code Math.random()} 사용 금지
     * </ul>
     * <b>시그니처를 {@code create(BotConfig)}로 바꿀 것.</b> 회원 ID만으로는 대상
     * 종목을 결정할 수 없어 기준가·재고를 읽을 수 없다 — {@code bot_config}의
     * {@code player_id}(봇 1 : 종목 1, §5)와 {@code params}가 함께 필요하다.
     * <p>
     * 호출 시점 주의: {@link BotEngine}이 <b>기존 주문을 취소한 뒤</b> 이 메서드를
     * 부른다. 스냅샷의 가용 현금·재고가 방금 해제된 예약을 반영해야 수량
     * 클램프(D44)가 올바로 계산된다.
     *
     * @param botMemberId 컨텍스트를 만들 봇의 회원 ID
     * @return 그 봇에게 보이는 시장 스냅샷
     */
    public BotContext create(long botMemberId) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
