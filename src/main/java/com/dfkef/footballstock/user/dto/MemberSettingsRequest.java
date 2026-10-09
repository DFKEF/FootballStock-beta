package com.dfkef.footballstock.user.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import tools.jackson.databind.JsonNode;
import com.dfkef.footballstock.user.domain.ChartType;
import com.dfkef.footballstock.user.domain.Theme;

/**
 * 회원 설정의 부분 변경 요청({@code PATCH /api/auth/my/settings}).
 * <p>생략한 항목은 기존 값을 유지한다. JSON의 명시적 null은 거절한다.
 *
 * @param tradeNotificationEnabled 체결 알림 수신 여부
 * @param dividendNotificationEnabled 배당 알림 수신 여부
 * @param fixtureNotificationEnabled 경기 알림 수신 여부
 * @param playerStatusNotificationEnabled 종목 상태 변경 알림 수신 여부
 * @param theme 화면 테마
 * @param defaultChart 기본 차트 종류
 */
public record MemberSettingsRequest(
        Boolean tradeNotificationEnabled,
        Boolean dividendNotificationEnabled,
        Boolean fixtureNotificationEnabled,
        Boolean playerStatusNotificationEnabled,
        Theme theme,
        ChartType defaultChart
) {

    /**
     * record 생성 전에 생략과 명시적 null을 구분해 부분 변경 요청을 읽는다.
     * <p><b>왜 JSON을 직접 읽나</b>: 기본 변환은 생략한 칸과 {@code null}로 보낸 칸을 둘 다 {@code null}로 만든다.
     * 그러면 "유지"와 "잘못된 값"을 나눌 수 없어서, 칸이 있는지부터 직접 확인한다.
     */
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static MemberSettingsRequest fromJson(JsonNode input) {
        if (!input.isObject()) {
            throw new IllegalArgumentException("Member settings must be an object");
        }

        // 화면 설정은 문자열로 읽은 뒤 열거형으로 바꾼다. 없는 이름이면 valueOf가 실패한다.
        String theme = readText(input, "theme");
        String defaultChart = readText(input, "defaultChart");

        return new MemberSettingsRequest(
                readBoolean(input, "tradeNotificationEnabled"),
                readBoolean(input, "dividendNotificationEnabled"),
                readBoolean(input, "fixtureNotificationEnabled"),
                readBoolean(input, "playerStatusNotificationEnabled"),
                theme == null ? null : Theme.valueOf(theme),
                defaultChart == null ? null : ChartType.valueOf(defaultChart));
    }

    /** 알림 항목은 생략할 수 있지만 null·문자열·숫자를 수신 여부로 받지 않는다. */
    private static Boolean readBoolean(JsonNode input, String name) {
        JsonNode value = input.get(name);
        if (value == null) {
            return null;
        }

        if (!value.isBoolean()) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return value.booleanValue();
    }

    /** 화면 설정은 생략할 수 있지만 null이나 문자열이 아닌 값은 거절한다. */
    private static String readText(JsonNode input, String name) {
        JsonNode value = input.get(name);
        if (value == null) {
            return null;
        }

        if (!value.isString()) {
            throw new IllegalArgumentException(name + " must be a string");
        }
        return value.stringValue();
    }
}
