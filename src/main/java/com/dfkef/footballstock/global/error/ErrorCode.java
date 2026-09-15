package com.dfkef.footballstock.global.error;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * 클라이언트 계약: 분기·표시는 code(상수 이름) 기준 — message는 개발자용, 표시 보장 없음.
 * message는 영어 고정 (공개 API 전환 대비 — Stripe식 "영어 + 안정된 code" 패턴).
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
    INVALID_PROFILE_IMAGE(HttpStatus.BAD_REQUEST, "Profile image must be a JPEG or PNG up to 5 MB"),

    DUPLICATE_LISTING(HttpStatus.CONFLICT, "Player is already listed"),
    INVALID_BOT_INTENSITY(HttpStatus.BAD_REQUEST, "Bot intensity must be exactly HIGH, LOW, or OFF"),
    PLAYER_NOT_LISTED(HttpStatus.CONFLICT, "Player is not listed for trading"),

    // 주문 접수 검증 (§4.1)
    PRICE_OUT_OF_BAND(HttpStatus.BAD_REQUEST, "Limit price is outside the ±30% band of the reference price (D16)"),
    SELF_CROSS_ORDER(HttpStatus.BAD_REQUEST, "Order would cross your own resting order on the opposite side"),
    INSUFFICIENT_BALANCE(HttpStatus.BAD_REQUEST, "Insufficient balance to reserve for this order"),
    INSUFFICIENT_HOLDING(HttpStatus.BAD_REQUEST, "Insufficient holdings to reserve for this order"),
    ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found"),
    ORDER_NOT_CANCELABLE(HttpStatus.CONFLICT, "Order is not cancelable (already FILLED or CANCELLED)"),
    BOT_TRADING_DISABLED(HttpStatus.CONFLICT, "Bot trading is disabled for this player"),

    PLAYER_NOT_FOUND(HttpStatus.NOT_FOUND, "Player not found"),
    HOLDING_NOT_FOUND(HttpStatus.NOT_FOUND, "Holding not found"),
    WATCHLIST_FOLDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Watchlist folder not found"),
    LEADERBOARD_ENTRY_NOT_FOUND(HttpStatus.NOT_FOUND, "Leaderboard entry not found"),
    NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "Notification not found"),
    FIXTURE_NOT_FOUND(HttpStatus.NOT_FOUND, "Fixture not found"),
    INVALID_FIXTURE(HttpStatus.BAD_REQUEST, "Fixture data is invalid or unsupported"),
    INVALID_REPLAY_FIXTURE_FILE(HttpStatus.BAD_REQUEST, "Replay fixture file must be a JSON object with externalFixtureId"),
    REPLAY_FIXTURE_FILE_CONFLICT(HttpStatus.CONFLICT, "Replay fixture file already exists with different content"),
    BONUS_NOT_ELIGIBLE(HttpStatus.CONFLICT, "Not eligible for daily bonus (total assets above threshold or already claimed, D25)");

    private final HttpStatus status;
    private final String message;
}
