package com.dfkef.footballstock.player.domain;

/** 관리자 상장 요청의 {@code ListingRequest.StatDecision}이 전달하는 통계 처리 선택. */
public enum ListingStatAction {

    /** 원본 평점은 보존하고 계산에는 중립 평점 6.5를 사용하도록 선택한다. */
    USE_NEUTRAL_RATING,

    /** 해당 통계를 상장 계산에서 제외하도록 선택한다. */
    EXCLUDE
}
