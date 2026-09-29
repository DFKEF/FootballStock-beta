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
 * 배당 기준일 스냅샷(D23) — 경기가 끝난(FT) 순간 "누가 이 선수 주식을 몇 주 갖고 있었나" 한 행.
 * <p>
 * <b>왜 있나</b> — 배당 금액은 하루 유예 뒤 최종 스탯으로 정하지만, 받을 사람과 수량은 FT 순간에 고정해야 한다.
 * 그래야 결과를 보고 산 사람이 배당만 챙기지 못한다(배당락). FT 이후에 사고판 수량은 이번 배당에 반영되지 않는다.
 * <p>
 * <b>만드는 곳</b> — {@code DividendService.onFullTime}(선수 락 아래). <b>읽는 곳</b> — {@code DividendService.settle}.
 * 키는 (경기, 선수, 회원) 세 개이며, 연관관계 필드를 그대로 키로 쓴다({@link DividendEntitlementId}).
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

    /** FT 시점 보유 수량 = {@code quantity + lockedQuantity}. 매도 주문에 묶인 주식도 아직 소유 주식이라 포함한다(S7). */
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
