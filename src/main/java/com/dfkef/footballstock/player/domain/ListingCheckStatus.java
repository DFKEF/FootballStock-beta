package com.dfkef.footballstock.player.domain;

/**
 * 상장 미리보기의 개별 검사 상태.
 * <p>{@code ListingService.previewListing}이 판단하고
 * {@code AdminPlayerResponse.Check}이 같은 이름의 JSON 문자열로 반환한다.</p>
 */
public enum ListingCheckStatus {

    /** 필요한 자료를 확인하고 검사를 통과했다. */
    PASSED,

    /** 자료 조회 또는 필수 조건 검사에 실패했다. */
    FAILED,

    /** 제외 대상이거나 선행 입력이 없어 검사를 수행하지 않았다. */
    SKIPPED
}
