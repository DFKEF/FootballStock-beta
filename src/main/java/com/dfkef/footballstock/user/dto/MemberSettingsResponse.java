package com.dfkef.footballstock.user.dto;

import com.dfkef.footballstock.user.domain.ChartType;
import com.dfkef.footballstock.user.domain.Theme;

/**
 * 저장된 회원 설정. {@code AuthService}가 GET·PATCH 설정 응답에 사용한다.
 *
 * @param tradeNotificationEnabled 체결 알림 수신 여부
 * @param dividendNotificationEnabled 배당 알림 수신 여부
 * @param fixtureNotificationEnabled 경기 알림 수신 여부
 * @param playerStatusNotificationEnabled 종목 상태 변경 알림 수신 여부
 * @param theme 화면 테마
 * @param defaultChart 기본 차트 종류
 */
public record MemberSettingsResponse(
        boolean tradeNotificationEnabled,
        boolean dividendNotificationEnabled,
        boolean fixtureNotificationEnabled,
        boolean playerStatusNotificationEnabled,
        Theme theme,
        ChartType defaultChart
) {
}
