package com.dfkef.footballstock.market.domain;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * {@link Watchlist}의 복합키 (member, player).
 * <p>
 * 파생 식별자 규칙(§3.2 규칙 4): 엔티티의 {@code @Id}가 연관관계 필드이므로
 * IdClass 필드명은 그 연관관계 필드명({@code member}, {@code player})을 따르고,
 * 타입만 대상 엔티티의 ID 타입({@code Long})을 쓴다. 이름이 어긋나면 컴파일은
 * 통과하고 JPA 부팅에서 실패한다.
 */
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class WatchlistId implements Serializable {

    private Long member;
    private Long player;
}
