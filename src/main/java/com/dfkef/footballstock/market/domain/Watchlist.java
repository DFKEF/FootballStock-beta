package com.dfkef.footballstock.market.domain;

import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 관심 종목(찜) — 회원이 특정 종목을 관심 목록에 담은 기록.
 * <p>
 * 돈·주식이 움직이지 않는 순수 편의 기능이다. {@link Holding}과 같은
 * (member, player) 복합키 구조이지만, 보유가 아니라 "지켜보는 중"을 뜻한다.
 * 모든 회원이 찜하는 것도, 모든 종목이 찜되는 것도 아니라 부분 참여 M:N이다.
 * <p>
 * 매핑 방식(§3.2): LAZY 단방향 연관관계. "내 관심목록"을 조회하며 종목 이름을
 * 함께 보여주려면 fetch join으로 한 번에 가져온다 — 목록을 돌며 {@code getPlayer()}를
 * 호출하면 N+1이 된다.
 */
@Entity
@IdClass(WatchlistId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Watchlist {

    @Id
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    private Member member;

    @Id
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id")
    private Player player;

    /** 찜한 시각. 주입된 {@code Clock}으로 세팅한다 (§3.5). */
    @Column(nullable = false)
    private Instant createdAt;
}
