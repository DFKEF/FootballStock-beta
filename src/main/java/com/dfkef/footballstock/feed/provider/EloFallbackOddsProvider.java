package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import org.springframework.stereotype.Component;

/**
 * Elo 폴백 odds — 어느 소스에도 odds가 없을 때의 최후 수단 (D36).
 * <p>
 * 실제 북메이커 odds가 아니라 두 팀의 Elo 레이팅 차이로 1X2 확률을 근사해
 * odds 모양으로 만들어낸다. 진짜 odds보다 부정확하므로 우선순위는 항상 마지막이다:
 * <pre>{@code
 * API-Football(스트레치) → 리플레이 JSON → 관리자 수기 → Elo 폴백
 * }</pre>
 * {@code oddsSource = "ELO_FALLBACK"}이 남으므로, 이 경기의 {@code w}가 근사값임을
 * 나중에도 식별할 수 있다.
 * <p>
 * 현재는 {@code fetchPreKickoff}를 구현하지 않아 {@code APIbasedSyncService.fetchAndSnapshotOdds}가 돌아도 빈 값을 돌려주고,
 * {@link #estimateFromElo}를 부르는 곳도 없다(아래 TODO대로 5단계 이후 필요할 때 구현).
 */
@Component
public class EloFallbackOddsProvider implements FixtureOddsProvider {

    @Override
    public String providerKey() {
        return "ELO_FALLBACK";
    }

    /**
     * 두 팀의 Elo 레이팅으로 1X2 odds를 근사한다.
     * <p>
     * TODO 5단계 이후 필요 시 (odds 없는 픽스처가 실제로 생기면): Elo 기대 승률
     * {@code E = 1 / (1 + 10^((상대 − 자기) / 400))}에 홈 어드밴티지 보정과
     * 무승부 배분을 얹어 odds로 환산한다. 전 과정 정수 연산 (D22) —
     * 지수 항은 milli 스케일 근사표로 대체한다. 팀 Elo 값의 출처(clubelo.com
     * CSV 스냅샷 또는 수기 시드)는 구현 시 결정.
     *
     * @param homeEloMilli 홈팀 Elo × 1,000
     * @param awayEloMilli 원정팀 Elo × 1,000
     * @return 근사된 1X2 odds
     */
    public OddsQuote estimateFromElo(long homeEloMilli, long awayEloMilli) {
        throw new UnsupportedOperationException("TODO 5단계 이후 필요 시");
    }
}
