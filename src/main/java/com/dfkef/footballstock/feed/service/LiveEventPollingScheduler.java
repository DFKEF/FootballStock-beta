package com.dfkef.footballstock.feed.service;

import org.springframework.stereotype.Component;

/**
 * 라이브 폴링의 심장박동 — <b>스트레치 (D29)</b>. 인터페이스 없음: 외부 소스가
 * 아니라 우리 오케스트레이션이고, 끌 때는 교체가 아니라 프로필/설정으로 끈다.
 * <p>
 * 이게 필요한 건 API-Football뿐이다. Replay는 자기 타이머로, Manual은 관리자
 * REST로 이벤트를 <b>밀어넣지만</b>(push), API-Football은 물어봐야만 데이터가
 * 오는(pull) 소스라 주기적으로 깨워주는 쪽이 따로 있어야 한다.
 */
@Component
public class LiveEventPollingScheduler {

    // TODO 5단계 이후 스트레치 (D29): FixtureRepository, ApiFootballEventProvider 주입

    /**
     * LIVE 경기를 폴링한다.
     * <p>
     * TODO 5단계 이후 스트레치 (D29): {@code @Scheduled(fixedDelay = ...)} — 주기 3~5분,
     * 값은 {@code market_config}로 외부화.
     * <ol>
     *   <li>{@code status = LIVE}인 fixture 조회 — 없으면 즉시 반환 (쿼터 절약)
     *   <li>각 경기를 {@code ApiFootballEventProvider.pollFixture}로 폴링
     *   <li>FT 판정도 이 루프에서 — 종료 감지 시 fixture를 {@code FINISHED}로
     *       바꾸는 ingest 경로를 태운다
     * </ol>
     * 시간 판정은 주입된 Clock 경유 (§6.4).
     */
    public void pollLiveFixtures() {
        throw new UnsupportedOperationException("TODO 5단계 이후 스트레치 (D29)");
    }
}
