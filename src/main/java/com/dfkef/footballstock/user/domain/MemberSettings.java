package com.dfkef.footballstock.user.domain;

import com.dfkef.footballstock.user.dto.MemberSettingsRequest;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원 한 명의 알림·화면 설정({@code member_settings}).
 * <p>{@code AuthService}가 조회·변경한다. 설정이 없는 기존 회원은 기본값으로 시작한다.
 * <p><b>기본값</b>: 체결·배당·경기 종료 알림은 켜짐, 종목 거래 상태 변경 알림은 꺼짐, 테마는 {@code LIGHT}, 기본 차트는 {@code LINE}.
 * <p><b>읽는 곳</b>: {@code NotificationService}(알림 종류별 수신 여부 확인).
 */
@Entity
@Table(name = "member_settings")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberSettings {

    /** 회원 ID. member 테이블의 ID를 그대로 기본 키로 쓴다. */
    @Id
    private Long memberId;

    /** 체결 알림 수신 여부. */
    @Column(nullable = false)
    private boolean tradeNotificationEnabled = true;

    /** 배당 알림 수신 여부. */
    @Column(nullable = false)
    private boolean dividendNotificationEnabled = true;

    /** 경기 종료 알림 수신 여부. */
    @Column(nullable = false)
    private boolean fixtureNotificationEnabled = true;

    /** 종목 거래 상태 변경 알림 수신 여부. 기본값은 꺼짐이다. */
    @Column(nullable = false)
    private boolean playerStatusNotificationEnabled;

    /** 화면 테마. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Theme theme = Theme.LIGHT;

    /** 선수 상세 화면에서 처음 보여 줄 차트. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ChartType defaultChart = ChartType.LINE;

    /** 설정이 없는 회원의 기본값을 만든다. 회원 ID는 member 테이블을 참조한다. 호출: {@code AuthService}, {@code NotificationService}. */
    public MemberSettings(long memberId) {
        this.memberId = memberId;
    }

    /** 요청에서 제공한 항목만 변경한다. 생략한 항목은 유지한다. 호출: {@code AuthService.updateSettings}. */
    public void update(MemberSettingsRequest request) {
        // 생략된 알림 설정은 유지하고 명시한 수신 여부만 반영한다.
        if (request.tradeNotificationEnabled() != null) {
            tradeNotificationEnabled = request.tradeNotificationEnabled();
        }
        if (request.dividendNotificationEnabled() != null) {
            dividendNotificationEnabled = request.dividendNotificationEnabled();
        }
        if (request.fixtureNotificationEnabled() != null) {
            fixtureNotificationEnabled = request.fixtureNotificationEnabled();
        }
        if (request.playerStatusNotificationEnabled() != null) {
            playerStatusNotificationEnabled = request.playerStatusNotificationEnabled();
        }

        // 화면 설정도 같은 부분 변경 규칙을 사용한다.
        if (request.theme() != null) {
            theme = request.theme();
        }
        if (request.defaultChart() != null) {
            defaultChart = request.defaultChart();
        }
    }
}
