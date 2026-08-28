package com.dfkef.footballstock.player.domain;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * {@link PlayerMatchStat}의 복합키 (fixture_id, player_id).
 * <p>
 * {@code HoldingId}와 같은 역할. 엔티티가 스칼라 ID를 쓰므로 필드명도 그대로
 * {@code fixtureId}/{@code playerId}다 (연관관계 매핑이면 파생 식별자 규칙에 따라
 * 이름이 달라진다 — §3.2 규칙 4, {@code WatchlistFolderItemId} 참고).
 */
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class PlayerMatchStatId implements Serializable {

    private Long fixtureId;
    private Long playerId;
}
