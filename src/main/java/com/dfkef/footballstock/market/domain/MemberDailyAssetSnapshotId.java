package com.dfkef.footballstock.market.domain;

import java.io.Serializable;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/** 복합키 (member_id, snapshot_date) — 회원별 하루 마감 총자산을 한 행으로 제한한다. */
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class MemberDailyAssetSnapshotId implements Serializable {

    private Long memberId;
    private LocalDate snapshotDate;
}
