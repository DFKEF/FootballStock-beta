package com.dfkef.footballstock.player.service;

import org.springframework.stereotype.Component;

/**
 * E[S]₀ 산정 — 순수 함수, DB 없이 단위 테스트 (§6.4 피라미드 ①).
 * 규칙 (§3.3): 최근 2시즌 70:30 가중평균, 분모는 팀 전체 경기(결장=0점 포함, D26),
 * 하한 0.5(=500milli)만·상한 없음(D26), 부분 데이터는 혼합 공식(D35②, n₀=5).
 */
@Component
public class Es0Calculator {

    /**
     * TODO Week 1: 시그니처부터 본인이 확정할 것 — 입력이 "시즌별 ΣS·팀경기수" 2건인지,
     * 경기 단위 리스트인지가 ListingRequest 모양을 결정한다.
     */
    public long calculateMilli() {
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
