package com.dfkef.footballstock.feed.provider;

/**
 * <h2>API-Football 응답 본문의 일일 요청 한도 오류</h2>
 *
 * <p>응답 본문의 {@code errors.requests}를 일반 HTTP 오류와 구분한다.<br>
 * 이 예외가 발생하면 일정 동기화와 라이브 폴링을 다음 UTC 0시까지 중지한다.</p>
 *
 * <p><b>던지는 곳</b> — {@code ApiFootballFixtureProvider.validateResponse}, {@code ApiFootballListingDataProvider.fetch}, {@code ApiFootballFixtureOddsProvider.fetchPreKickoff}.<br>
 * <b>받는 곳</b> — 일정 동기화·라이브 폴링·정산 직전 확인이 이 예외를 잡아 {@code APIbasedSyncService.pauseForRequestLimit}으로 넘긴다.</p>
 */
public class ApiFootballRequestLimitException extends RuntimeException {

    /**
     * API 응답 본문에서 확인한 요청 한도 오류를 만든다.
     *
     * @param message API가 반환한 요청 한도 오류 설명
     */
    public ApiFootballRequestLimitException(String message) {
        super(message);
    }

    /**
     * 원인 예외를 보존한 일일 요청 한도 오류를 만든다.
     * <p>
     * 현재 운영 코드에서 이 생성자를 쓰는 곳은 없다.
     *
     * @param message API 응답 본문에서 확인한 요청 한도 오류 설명
     * @param cause 응답 본문을 처리하다 발생한 원인 예외
     */
    public ApiFootballRequestLimitException(String message, Throwable cause) {
        super(message, cause);
    }
}
