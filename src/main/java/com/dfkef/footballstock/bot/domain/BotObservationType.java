package com.dfkef.footballstock.bot.domain;

/** 관측 기록과 전략 입력이 공유하는 입력 종류. DB에는 상수 이름을 저장한다. */
public enum BotObservationType {
    /** 공통 저장 경로로 받은 경기 사건·뉴스. */
    EVENT,
    /** 선수의 라이브 평점 스냅샷. */
    RATING
}
