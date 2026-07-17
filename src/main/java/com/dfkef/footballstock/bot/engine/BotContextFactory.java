package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BotContextFactory {

    private final PlayerMatchEventRepository eventRepository;
    private final Clock clock;

    /**
     * TODO Week 3 (D31):
     *   - 반응 지연: receivedAt ≤ clock.instant() − bot.reactionLatency 이벤트만 노출
     *   - 지연·지터는 hash(bot_id, event_id) 시드로 결정론적 — Math.random() 금지!
     */
    public BotContext create(long botMemberId /* TODO 봇 파라미터 */) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
