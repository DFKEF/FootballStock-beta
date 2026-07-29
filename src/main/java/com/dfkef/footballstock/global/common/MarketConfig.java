package com.dfkef.footballstock.global.common;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** §5 market_config — 배당 계수·수수료율 등 튜닝 파라미터 (§3.5 전부 여기로 외부화). */
@Entity
@Table(name = "market_config")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MarketConfig {

    @Id
    @Column(name = "config_key")
    private String key;

    @Column(name = "config_value", nullable = false)
    private String value;
}
