package com.dfkef.footballstock.player.provider;

import java.util.List;
import org.springframework.stereotype.Component;

/**
 * API-Football 어댑터 (§3.3) — 무료 티어 {@code /players?id&season}.
 * <pre>{@code
 * GET https://v3.football.api-sports.io/players?id={playerId}&season={season}
 * 헤더: x-apisports-key
 * }</pre>
 * 응답의 {@code statistics[]}가 그 시즌 뛴 <b>대회마다</b> 한 항목씩 들어 있어
 * {@link PlayerSeasonStatsProvider.SeasonCompetitionStats}와 1:1로 대응한다.
 * <p>
 * <b>실측으로 확인한 무료 티어 제약 (2026-07-17):</b>
 * <ul>
 *   <li>시즌 2022~2024만 열린다. 그 밖은 {@code "Free plans do not have access to
 *       this season"}으로 즉시 거부 — 하루 100콜 쿼터와는 별개의 축이다
 *   <li>일부 리그({@code league=292} K리그 등)는 <b>에러 없이 빈 응답</b>을 준다.
 *       평점이 없는 리그이므로 상장 대상에서 제외해야 한다 (§3.3)
 * </ul>
 * 자세한 내용은 {@code Markdown/Project/FootballStock/API-FOOTBALL-NOTES.md} 참조.
 * <p>
 * API 키는 환경변수로만 주입한다 — 소스·문서 어디에도 평문 커밋 금지.
 */
@Component
public class ApiFootballPlayerStatsProvider implements PlayerSeasonStatsProvider {

    @Override
    public String providerKey() {
        return "API_FOOTBALL";
    }

    /**
     * TODO Week 1: {@code RestClient}로 호출 → {@code statistics[]}를 대회별로 매핑.
     * <ol>
     *   <li>{@code league.country} → {@code associationName}
     *   <li>{@code league.name}·{@code league.type} → {@link
     *       com.dfkef.footballstock.player.domain.CompetitionType} 매핑 테이블
     *       (예: {@code "UEFA Champions League"} → {@code UEFA_CHAMPIONS_LEAGUE},
     *       {@code "FA Cup"} → {@code DOMESTIC_CUP_PRIMARY})
     *   <li>{@code games.rating}(문자열 실수)을 × 1,000 정수로 환산 — 없으면 상장 실패
     *   <li>{@code cards.red} → {@code redCards}, {@code games.lineups} → {@code lineups}
     * </ol>
     * 시즌 윈도우 밖 요청은 호출 전에 거부해 쿼터를 아낀다.
     * 매핑 테이블에 없는 대회를 만나면 1.0으로 넘기지 말고 실패시킨다 (D41 정신).
     */
    @Override
    public List<SeasonCompetitionStats> fetchSeasonStats(long externalPlayerId, int season) {
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
