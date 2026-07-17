package com.dfkef.footballstock.economy.domain;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class DividendEntitlementId implements Serializable {

    private Long fixtureId;
    private Long playerId;
    private Long memberId;
}
