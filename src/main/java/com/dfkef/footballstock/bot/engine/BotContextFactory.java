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
     * TODO 파라미터 목록에 봇 파라미터(지연·지터 시드 등)를 추가할 것.
     *
     * @param botMemberId 컨텍스트를 만들 봇의 회원 ID
     * @return 그 봇에게 보이는 시장 스냅샷
     */
    public BotContext create(long botMemberId) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
