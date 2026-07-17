package com.dfkef.footballstock.economy.service;

import org.springframework.stereotype.Component;

/**
 * 스탯 점수 S — 순수 함수 (§3.3 공식):
 *   S = 출전 기본점(60분+ 1.0 / 1~59분 0.5) + 골×8 + 도움×5
 *     + 클린시트×2 (그 경기 라인업 포지션이 DF & 60분+ & 팀 무실점 — D27/D33)
 *     + max(평점−6.5, 0)×2 − 퇴장×4,  S<0이면 0 클램프
 * 입력은 "유효 이벤트 집합"(supersede 체인 말단, §5) — VAR 취소된 골은 이미 걸러져 온다.
 */
@Component
public class StatScoreCalculator {

    /** 반환은 S × 1000 고정 스케일 (D22 — 부동소수점 금지). */
    public long calculateMilli(/* TODO Week 3: 시그니처 본인 확정 — 이벤트 리스트? 집계 스탯? */) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
