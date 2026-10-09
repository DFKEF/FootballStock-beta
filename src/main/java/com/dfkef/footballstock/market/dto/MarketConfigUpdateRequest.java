package com.dfkef.footballstock.market.dto;

/**
 * 관리자 시장 설정 한 개의 변경 요청. 키는 경로에서 받는다.
 * @param value 기존 설정 키에 저장할 문자열 값
 */
public record MarketConfigUpdateRequest(String value) {
}
