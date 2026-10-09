package com.dfkef.footballstock.market.dto;

import java.util.Map;
import java.util.Set;

/**
 * 시장 설정과 변경 후 서버 재시작이 필요한 설정 키.
 * @param values 저장된 키와 문자열 값. 숫자 단위는 각 설정 키의 기존 계약을 따른다
 * @param restartRequiredKeys 변경 후 재시작해야 적용되는 키
 */
public record MarketConfigResponse(Map<String, String> values, Set<String> restartRequiredKeys) {
    public MarketConfigResponse {
        values = Map.copyOf(values);
        restartRequiredKeys = Set.copyOf(restartRequiredKeys);
    }
}
