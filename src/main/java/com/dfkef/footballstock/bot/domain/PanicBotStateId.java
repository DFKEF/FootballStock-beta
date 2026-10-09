package com.dfkef.footballstock.bot.domain;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * 패닉 봇·경기 상태의 복합 키. JPA {@code @IdClass}가 요구하는 모양이라 필드 이름이 {@link PanicBotState}의 키 필드와 같아야 한다.
 * <b>쓰는 곳</b> — {@code PanicBotStateRepository.findById}({@code BotDecisionService.saveDecision}).
 */
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class PanicBotStateId implements Serializable {
    private Long botId;
    private Long fixtureId;
}
