package com.dfkef.footballstock.global.error;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * 클라이언트에 돌려줄 비즈니스 오류 목록 — 상수마다 HTTP 상태와 영어 메시지를 가진다.
 * <p>
 * <b>계약</b> — 클라이언트는 {@code code}(상수 이름)로 분기·표시한다. {@code message}는 개발자용이고 표시를 보장하지 않으며,
 * 공개 API 전환에 대비해 영어로 고정한다("영어 메시지 + 안정된 code" 방식).
 * <p>
 * <b>쓰는 곳</b> — 서비스·도메인이 {@code new BusinessException(ErrorCode.X)}로 던지고 {@link GlobalExceptionHandler}가 응답으로 바꾼다.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    // 인증
    DUPLICATE_EMAIL(HttpStatus.CONFLICT, "Email is already registered"),
    DUPLICATE_NICKNAME(HttpStatus.CONFLICT, "Nickname is already registered"),
    DUPLICATE_MEMBER(HttpStatus.CONFLICT, "Email or nickname is already registered"),
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "Invalid email or password"),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "Invalid or expired refresh token"),
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "Member not found"),
    ACCOUNT_WITHDRAWAL_NOT_ALLOWED(HttpStatus.CONFLICT, "Sell all shares before withdrawing the account"),
    ACCOUNT_WITHDRAWAL_CONFLICT(HttpStatus.CONFLICT, "Account assets changed; retry account withdrawal"),
    INVALID_PROFILE_IMAGE(HttpStatus.BAD_REQUEST, "Profile image must be a JPEG or PNG up to 5 MB"),

    // 상장·봇 강도·거래 상태
    DUPLICATE_LISTING(HttpStatus.CONFLICT, "Player is already listed"),
    LISTING_REVIEW_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY, "Listing statistics require administrator review"),
    INVALID_LISTING_STAT_DECISION(HttpStatus.BAD_REQUEST, "Listing statistic decision is invalid"),
    LISTING_DATA_INSUFFICIENT(HttpStatus.UNPROCESSABLE_ENTITY, "Listing data is insufficient"),
    INVALID_CURRENT_CLUB(HttpStatus.BAD_REQUEST, "Selected team is not a verified current club candidate"),
    INVALID_BOT_INTENSITY(HttpStatus.BAD_REQUEST, "Bot intensity must be exactly HIGH, LOW, or OFF"),
    INVALID_MARKET_CONFIG(HttpStatus.BAD_REQUEST, "Market configuration key or value is invalid"),
    INVALID_TRADING_STATUS(HttpStatus.BAD_REQUEST, "Trading status must be exactly LISTED or SUSPENDED"),
    INVALID_TRADING_STOP_REASON(HttpStatus.BAD_REQUEST, "Trading stop reason must contain 1 to 255 characters"),
    PLAYER_NOT_LISTED(HttpStatus.CONFLICT, "Player is not listed for trading"),

    // 주문 접수 검증 (§4.1)
    PRICE_OUT_OF_BAND(HttpStatus.BAD_REQUEST, "Limit price is outside the ±30% band of the reference price (D16)"),
    SELF_CROSS_ORDER(HttpStatus.BAD_REQUEST, "Order would cross your own resting order on the opposite side"),
    INSUFFICIENT_BALANCE(HttpStatus.BAD_REQUEST, "Insufficient balance to reserve for this order"),
    INSUFFICIENT_HOLDING(HttpStatus.BAD_REQUEST, "Insufficient holdings to reserve for this order"),
    ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found"),
    ORDER_NOT_CANCELABLE(HttpStatus.CONFLICT, "Order is not cancelable (already FILLED or CANCELLED)"),
    BOT_TRADING_DISABLED(HttpStatus.CONFLICT, "Bot trading is disabled for this player"),

    // 조회 대상 없음·경기 데이터 입력 오류·보너스 자격
    PLAYER_NOT_FOUND(HttpStatus.NOT_FOUND, "Player not found"),
    HOLDING_NOT_FOUND(HttpStatus.NOT_FOUND, "Holding not found"),
    WATCHLIST_FOLDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Watchlist folder not found"),
    LEADERBOARD_ENTRY_NOT_FOUND(HttpStatus.NOT_FOUND, "Leaderboard entry not found"),
    NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "Notification not found"),
    FIXTURE_NOT_FOUND(HttpStatus.NOT_FOUND, "Fixture not found"),
    INVALID_FIXTURE(HttpStatus.BAD_REQUEST, "Fixture data is invalid or unsupported"),
    INVALID_REPLAY_FIXTURE_FILE(HttpStatus.BAD_REQUEST, "Replay fixture file must contain a supported JSON fixture object"),
    REPLAY_FIXTURE_FILE_CONFLICT(HttpStatus.CONFLICT, "Replay fixture file already exists with different content"),
    BONUS_NOT_ELIGIBLE(HttpStatus.CONFLICT, "Not eligible for daily bonus (total assets above threshold or already claimed, D25)");

    /** 응답 HTTP 상태. */
    private final HttpStatus status;
    /** 개발자용 영어 메시지. 응답의 {@code detail}로 나간다. */
    private final String message;
}
