package com.dfkef.footballstock.feed.domain;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * {@link FixtureListedPlayer}의 복합키 (fixture_id, player_id).
 * <p>
 * {@code PlayerMatchStatId}와 같은 역할이다. 엔티티가 스칼라 ID를 쓰므로 필드명도
 * 그대로 {@code fixtureId}/{@code playerId}다.
 * <p>
 * <b>쓰는 곳</b> — {@code FixtureListedPlayerRepository}의 ID 타입, {@code FixtureSettlementService.supplementPlayer}의 명단 존재 확인.
 */
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class FixtureListedPlayerId implements Serializable {

    private Long fixtureId;
    private Long playerId;
}
