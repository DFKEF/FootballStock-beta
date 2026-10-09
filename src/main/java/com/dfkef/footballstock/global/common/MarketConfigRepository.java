package com.dfkef.footballstock.global.common;

import org.springframework.data.jpa.repository.JpaRepository;

/** {@link MarketConfig} 행을 키로 읽는 저장소. 코드에서는 {@link MarketConfigService}만 읽기 용도로 쓴다. */
public interface MarketConfigRepository extends JpaRepository<MarketConfig, String> {
}
