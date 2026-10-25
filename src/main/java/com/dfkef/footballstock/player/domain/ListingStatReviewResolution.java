package com.dfkef.footballstock.player.domain;

/** 미리보기·상장 응답의 {@code AdminPlayerResponse.StatReview}가 표현하는 통계 처리 상태. */
public enum ListingStatReviewResolution {

    /** 출전 시간 결측으로 계산에서 자동 제외된 상태. */
    AUTO_EXCLUDED,

    /** 평점 결측에 대한 관리자 선택이 필요한 상태. */
    REVIEW_REQUIRED,

    /** 관리자가 계산용 중립 평점 6.5 사용을 선택한 상태. */
    ADMIN_NEUTRAL,

    /** 관리자가 해당 통계의 계산 제외를 선택한 상태. */
    ADMIN_EXCLUDED
}
