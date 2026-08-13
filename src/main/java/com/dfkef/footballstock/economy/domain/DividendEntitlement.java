package com.dfkef.footballstock.economy.domain;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 배당 기준일 스냅샷(record date, D23) — FT(경기 종료) 시점의 보유량을 기록한다.
 * <p>
 * 선수 락 아래에서 생성하며, 지급은 오직 이 스냅샷을 기준으로 한다. FT 이후에
 * 매수한 회원은 이번 배당을 받지 못한다(배당락).
 */
@Entity
@IdClass(DividendEntitlementId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DividendEntitlement {

//    @Id
//    private Long fixtureId;

    @Id
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fixture_id", nullable = false)
    private Fixture fixture;

    @Id
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "player_id", nullable = false)
    private Player player;

    @Id
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Column(nullable = false)
    private long quantityAtFt;

    @Builder
    private DividendEntitlement(Fixture fixture, Player player, Member member, long quantityAtFt) {
        this.fixture = fixture;
        this.player = player;
        this.member = member;
        this.quantityAtFt = quantityAtFt;
    }
}
