package com.dfkef.footballstock.feed.provider;

import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * API-Football odds 어댑터 — <b>스트레치 (D29)</b>.
 * <pre>{@code
 * GET https://v3.football.api-sports.io/odds?fixture={externalFixtureId}
 * 헤더: x-apisports-key
 * }</pre>
 * 무료 티어는 최근 7일 odds만 제공한다 (§8.2 provider 비교표) — 현재 시즌
 * 라이브 운영에서만 의미가 있고, MVP는 Replay·Manual odds로 완결한다.
 */
@Component
public class ApiFootballFixtureOddsProvider implements FixtureOddsProvider {

    @Override
    public String providerKey() {
        return "API_FOOTBALL";
    }

    /**
     * 킥오프 전 1X2 odds를 조회한다.
     * <p>
     * TODO 5단계 이후 스트레치 (D29): {@code RestClient} 호출 → 여러 북메이커 응답 중 하나를
     * 골라(선정 기준은 구현 시 결정 — 첫 응답 또는 중앙값) × 1,000 정수로 환산.
     * odds가 아직 안 열렸으면 empty — 호출부가 다른 소스로 폴백한다.
     *
     * @param externalFixtureId 정본 경기 번호 (API-Football 번호 체계, §5)
     * @return 킥오프 전 odds. 미제공 시 empty
     */
    public Optional<OddsQuote> fetchPreKickoffOdds(String externalFixtureId) {
        throw new UnsupportedOperationException("TODO 5단계 이후 스트레치 (D29)");
    }
}
