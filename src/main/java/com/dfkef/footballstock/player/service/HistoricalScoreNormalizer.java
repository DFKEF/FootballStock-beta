package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.dto.StatScoreData.StatScore;
import org.springframework.stereotype.Component;

/**
 * 과거 경기 점수 환산기 (D41) — 리그 강도 계수 {@code c}를 아는 유일한 클래스.
 * <p>
 * 두 가지 일을 한다:
 * <ol>
 *   <li>{@link #coefficientFor} — 이 경기에 <b>어떤 {@code c}가 적용되는지 판정</b>.
 *       같은 선수의 같은 시즌이라도 리그전·국내컵·챔스가 서로 다른 {@code c}를 받는다.
 *   <li>{@link #adjustedTotalMilli} — 그 {@code c}를 <b>생산 항에만</b> 곱해 {@code S*}를 낸다.
 * </ol>
 * 출전 기본점은 리그와 무관하므로 제외한다 — 포르투갈에서 90분 뛰나 EPL에서 90분
 * 뛰나 출전점은 같다. 총점에 곱하면 생산 비중이 91%인 공격수와 40%인 수비형
 * 미드필더가 같은 배수를 받아, 실측상 공격수는 부족 보정(−0.140)되고 미드필더는
 * 과잉 보정(+0.238)된다 (이적 전후 28건).
 * <p>
 * <b>상장 시 E[S]₀ 산정 전용이다.</b> 실제 경기 배당 경로(S × D × w)에서는 호출을
 * 금지한다 (D36/D41). 구조적 가드: {@code DividendService}는
 * {@code LeagueStrengthSnapshotRepository}를 주입받지 않으므로 애초에 넘길
 * {@code c}를 구할 수 없고, {@code StatScore}의 API에도 계수를 넣을 자리가 없다.
 * <p>
 * 대회 factor는 캘리브레이션 없는 고정 공개 상수다 (D41 정밀도 경계 가드 —
 * 오차 상한 2~3%로 허용 범위).
 * <p>
 * <b>호출하는 곳</b> — {@code ListingService.adjustedScoreSumMilli}가 대회 조각마다 {@link #coefficientFor} → {@link #adjustedTotalMilli} 순으로 부른다.
 */
@Component
public class HistoricalScoreNormalizer {

    /** milli 스케일 기준값 — {@code c × 1,000}에서 스케일을 되돌릴 때 쓴다. */
    private static final long MILLI = 1_000L;

    /**
     * 경기 하나에 적용할 리그 강도 계수 {@code c}를 고른다 (D41).
     * <p>
     * 대회 유형에 따라 세 갈래로 분기한다:
     * <ul>
     *   <li>{@code DOMESTIC_LEAGUE} → {@code leagueMultiplierMilli} 그대로
     *       ({@code competitionFactorMilli}는 쓰지 않는다)
     *   <li>국내 컵 3종 → 같은 팀·시즌의 국내 리그
     *       {@code leagueMultiplierMilli × competitionFactorMilli / 1000}
     *   <li>UEFA 대회 4종, 비UEFA 대륙 대항전 5종, FIFA 클럽월드컵
     *       → {@code competitionFactorMilli} 그대로
     *       (리그 강도를 쓰지 않는다 — 챔스는 어느 나라 팀이 나오든 챔스다)
     *   <li>{@code EXCLUDED_FROM_ES0} → 예외. 제외 대회는 여기 오기 전에 걸러져야 한다
     * </ul>
     *
     * @param type                    경기의 대회 유형
     * @param leagueMultiplierMilli   국내 리그면 해당 행의 {@code league.id}, 국내 컵이면
     *                                같은 {@code team.id}·시즌의 국내 리그 {@code league.id}로
     *                                조회한 동결 multiplier × 1,000. UEFA 대회에서는 무시한다
     * @param competitionFactorMilli  대회 factor × 1,000 ({@code market_config})
     * @return {@code c × 1,000}
     */
    public long coefficientFor(CompetitionType type, long leagueMultiplierMilli,
                               long competitionFactorMilli) {
        return switch (type) {
            case DOMESTIC_LEAGUE -> leagueMultiplierMilli;

            case DOMESTIC_SUPER_CUP, DOMESTIC_CUP_PRIMARY, DOMESTIC_CUP_SECONDARY ->
                    Math.floorDiv(leagueMultiplierMilli * competitionFactorMilli, MILLI);

            case UEFA_CHAMPIONS_LEAGUE, UEFA_SUPER_CUP, UEFA_EUROPA_LEAGUE, UEFA_CONFERENCE_LEAGUE,
                    CONMEBOL_LIBERTADORES, AFC_CHAMPIONS_LEAGUE, CAF_CHAMPIONS_LEAGUE,
                    CONCACAF_CHAMPIONS_CUP, OFC_CHAMPIONS_LEAGUE, FIFA_CLUB_WORLD_CUP ->
                    competitionFactorMilli;

            // 여기 도달했다면 상위 필터가 빠진 것이다. 계수를 만들어주면 안 된다.
            case EXCLUDED_FROM_ES0 -> throw new IllegalStateException(
                    "EXCLUDED_FROM_ES0 must be filtered out before coefficient lookup.");
        };
    }

    /**
     * {@code c}를 생산 항에만 곱해 환산점수 {@code S*}를 만든다 (D41).
     * <p>
     * 출전 기본점과 퇴장 페널티는 <b>그대로 통과</b>시킨다. 이 메서드의 형태 자체가
     * D41의 핵심 규칙을 강제한다 — 구조상 {@code appearanceBase}에 {@code c}가
     * 닿을 수 없다. 단위 테스트는 이 불변식을 행동으로 단언할 것(§6.4):
     * 생산이 0인 {@code StatScore}는 어떤 {@code c}를 줘도 총점이 같아야 한다.
     * <p>
     * 스케일된 {@code StatScore}는 <b>지역 변수로만 존재한다.</b> 밖으로 내보내면
     * raw와 타입이 같으면서 필드 의미만 다른 객체가 돌아다녀 이중 적용을
     * 컴파일러가 못 잡는다. 0 하한 규칙은 {@link StatScore#totalMilli()} 한 곳에만
     * 정의돼 있으므로 여기서 다시 구현하지 않는다.
     * <p>
     * {@code production}은 양방향 평점 때문에 음수가 될 수 있다.
     * {@code floorDiv}는 양수와 음수 모두 음의 무한대 방향으로 내리므로,
     * 나누어떨어지지 않는 음수 생산 항은 단순 {@code /}보다 최대 1 milli 더 낮아진다.
     * 이 보수적 내림을 정수 연산 계약으로 유지한다 (D22).
     *
     * @param raw              {@code StatScoreCalculator}가 계산한 원본 성분
     * @param coefficientMilli {@code c × 1,000} — {@link #coefficientFor}의 반환값
     * @return {@code S* × 1,000}
     */
    public long adjustedTotalMilli(StatScore raw, long coefficientMilli) {
        return new StatScore(
                raw.appearanceBaseMilli(),
                Math.floorDiv(raw.productionMilli() * coefficientMilli, MILLI),
                raw.redCardPenaltyMilli())
                .totalMilli();
    }
}
