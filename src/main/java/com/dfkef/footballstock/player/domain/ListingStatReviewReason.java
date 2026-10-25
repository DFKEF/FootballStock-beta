package com.dfkef.footballstock.player.domain;

/** 미리보기·상장 응답의 {@code AdminPlayerResponse.StatReview}가 표현하는 통계 결측 사유. */
public enum ListingStatReviewReason {

    /** 원본 출전 시간이 없거나 누락됐다. 명시적 0분과 구분한다. */
    MISSING_MINUTES,

    /** 원본 평균 평점이 없거나 누락됐다. */
    MISSING_RATING
}
