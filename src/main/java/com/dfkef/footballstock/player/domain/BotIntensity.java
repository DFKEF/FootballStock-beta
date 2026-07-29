package com.dfkef.footballstock.player.domain;

/** D10 — 선수별 봇 강도, 관리자 수동 조절. 자동 감쇠는 확장 단계. */
public enum BotIntensity {
    /** 높은 봇 참여 강도. */
    HIGH,
    /** 낮은 봇 참여 강도. */
    LOW,
    /** 해당 선수의 봇 참여 중지. */
    OFF
}
