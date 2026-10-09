package com.dfkef.footballstock.market.domain;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * {@link Holding}의 복합키 (member_id, player_id) — JPA 규칙상 Serializable + equals/hashCode 필요.
 * <p>
 * <b>쓰는 곳</b> — {@code HoldingRepository}의 ID 타입.
 */
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class HoldingId implements Serializable {

    private Long memberId;
    private Long playerId;
}
