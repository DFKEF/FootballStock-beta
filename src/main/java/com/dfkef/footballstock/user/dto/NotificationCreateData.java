package com.dfkef.footballstock.user.dto;

import com.dfkef.footballstock.user.domain.NotificationType;

/**
 * 생산자가 확정한 사건·수신자·금액과 문구 재료.
 * <p><b>만드는 곳</b>: {@code MatchingEngine}, {@code EventIngestService}, {@code FixtureSettlementService},
 * {@code NotificationService}(관리자 공지·선수 상태 변경). <b>받는 곳</b>: {@code NotificationService.createNotification}.
 *
 * @param memberId 받을 회원 ID
 * @param type 알림 종류
 * @param sourceKey 중복을 막는 사건 키. 체결은 체결 ID, 경기는 경기 ID, 공지·상태 변경은 UUID
 * @param playerName 문구에 넣을 선수 이름. 관리자 공지면 제목
 * @param playerCount 경기 알림에 묶인 선수 수. 없으면 {@code null}
 * @param amountUnit 체결·배당 금액(unit). 없으면 {@code null}
 * @param detail 종류별 추가 문구. 체결이면 매수·매도, 상태 변경이면 바뀐 상태, 공지면 본문
 */
public record NotificationCreateData(
        long memberId,
        NotificationType type,
        String sourceKey,
        String playerName,
        Integer playerCount,
        Long amountUnit,
        String detail
) {
}
