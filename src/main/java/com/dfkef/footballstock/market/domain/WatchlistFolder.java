package com.dfkef.footballstock.market.domain;

import com.dfkef.footballstock.user.domain.Member;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 회원이 관심 종목을 묶는 폴더. 이름과 순서는 사용자 데이터로 저장한다. */
@Entity
@Table(name = "watchlist_folder")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WatchlistFolder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(nullable = false)
    private int sortOrder;

    @Builder
    private WatchlistFolder(Member member, String name, int sortOrder) {
        this.member = member;
        this.name = name;
        this.sortOrder = sortOrder;
    }

    /** 사용자가 지정한 폴더 이름으로 변경한다. */
    public void rename(String name) {
        this.name = name;
    }

    /** 사용자가 지정한 표시 순서로 변경한다. */
    public void changeSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }
}
