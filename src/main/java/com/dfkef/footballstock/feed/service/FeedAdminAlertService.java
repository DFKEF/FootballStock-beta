package com.dfkef.footballstock.feed.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 피드 수집 중 사람의 확인이 필요한 문제를 하나의 관리자 로그 형식으로 남긴다.
 * <p>
 * <b>호출하는 곳</b> — {@code APIbasedSyncService}(요청 한도 소진, 30분 전 odds·소속 확인 실패),
 * {@code LiveEventPollingScheduler}(FT인데 odds 없음), {@code FixtureSettlementService}(마지막 확인에서 FT가 아닌 응답, odds가 없어 보류).
 */
@Slf4j
@Service
public class FeedAdminAlertService {

    /**
     * 아직 알림 채널이 정해지지 않은 운영 문제를 {@code [ADMIN]} 오류 로그로 남긴다.
     *
     * @param message 운영자가 확인할 영문 메시지
     * @param arguments 메시지 자리표시자에 넣을 값
     */
    public void alert(String message, Object... arguments) {
        log.error("[ADMIN] " + message, arguments);
    }
}
