package com.dfkef.footballstock.player.domain;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * {@link Es0SeasonInputSnapshot}의 복합키 (player_id, season_year).
 * <p>
 * 엔티티가 스칼라 ID를 쓰므로 필드명도 그대로다 ({@link PlayerMatchStatId}와 같은 규칙).
 * <p>
 * <b>쓰는 곳</b> — {@code Es0SeasonInputSnapshotRepository}의 ID 타입으로만 쓰인다.
 */
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class Es0SeasonInputId implements Serializable {

    private Long playerId;
    private Integer seasonYear;
}
