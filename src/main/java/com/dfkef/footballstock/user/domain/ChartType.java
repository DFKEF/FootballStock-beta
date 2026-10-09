package com.dfkef.footballstock.user.domain;

/** 선수 상세 화면에서 처음 표시할 차트 종류. 저장하는 곳: {@code MemberSettings.defaultChart}. */
public enum ChartType {
    /** 선 차트. 기본값. */
    LINE,
    /** 봉 차트. */
    CANDLE
}
