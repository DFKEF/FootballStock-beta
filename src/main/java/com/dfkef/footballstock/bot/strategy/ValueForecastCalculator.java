package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.dto.ValueForecastData.Forecast;
import com.dfkef.footballstock.bot.dto.ValueForecastData.Observation;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Value 배당 전망 계산기 (FORMULAS §9) — 순수 함수, DB·Clock을 읽지 않는다.
 * <p>
 * 출전율 {@code p}(ppm)와 출전 시 {@code S×D} 추정 {@code q}(주당 unit)로
 * 팀 경기당 배당 전망 {@code μ = p×q}와 평가가 {@code F = μ/r}(pt)을 만든다.
 * {@code q}는 상대 난이도를 제거한 능력치가 아니며 {@code w}를 곱하지 않는다.
 * 기존 {@link FairValueCalculator}의 {@code 상장가 × E[s]}와 단위·입력이 다른 별도 모델이다.
 * <p>
 * <b>왜 있나</b> — Value 봇이 "이 선수가 앞으로 팀 경기당 주당 얼마를 배당할까"를 FT 결과만으로 추정하고,
 * 그 배당을 수익률 r로 나눈 평가가 F를 실제 호가와 비교하게 하려고 둔다(BOT-DESIGN §7.3).
 * <p>
 * <b>흐름</b> — 상장 때 {@link #initialParticipationPpm}으로 p₀를 저장하고, 틱마다 {@link #fold}가
 * p₀·q₀에서 시작해 FT 관측을 시간순으로 반영한 뒤 μ·F를 만든다.
 * <p>
 * <b>호출하는 곳</b> — {@code BotProvisioningService}(상장 때 p₀·q₀), {@code ValueTradingCycleService}(FT 관측 fold).
 */
@Component
public class ValueForecastCalculator {

    /** 모델 이름. 관측식·단위를 바꾸면 이 이름을 그대로 쓰지 않는다. */

    /** 평가 수익률 r = 팀 경기당 0.2% = 20bp. */
    public static final int REQUIRED_YIELD_BP = 20;

    /** p의 상한 1,000,000ppm = 100%. */
    public static final long PPM_DENOMINATOR = 1_000_000L;

    /** bp 분모 — 10,000bp = 100%. */
    private static final long BP_DENOMINATOR = 10_000L;

    /** 1bp = 100ppm. p₀=0 복구에서 αp(bp)를 p(ppm)로 옮길 때 쓴다. */
    private static final long PPM_PER_BP = 100L;

    /**
     * 최근·이전 시즌의 출전율로 p₀를 구한다.
     * <p>
     * 시즌마다 출전 수를 팀 경기 수로 먼저 잘라(출전율 최대 100%) 한 시즌의 초과가 다른 시즌의 결장을
     * 상쇄하지 않게 한 뒤, {@code floor((0.7×최근 + 0.3×이전) × 1,000,000)}을 한 번만 내린다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotProvisioningService.provision}(상장 때 한 번. 결과를 {@code player.participation_baseline_ppm}에 저장).
     *
     * @param recentAppearances 최근 시즌 포함 대회 출전 수. 자료가 없으면 {@code null}
     * @param recentTeamGames 최근 시즌 소속 구간 팀 경기 수
     * @param previousAppearances 이전 시즌 포함 대회 출전 수. 자료가 없으면 {@code null}
     * @param previousTeamGames 이전 시즌 소속 구간 팀 경기 수
     * @return p₀(ppm). 자료가 없거나 팀 경기 수가 0 이하면 {@code null}
     */
    public Long initialParticipationPpm(Integer recentAppearances, int recentTeamGames,
                                        Integer previousAppearances, int previousTeamGames) {
        if (recentAppearances == null || previousAppearances == null
                || recentTeamGames <= 0 || previousTeamGames <= 0
                || recentAppearances < 0 || previousAppearances < 0) {
            return null;
        }
        long recent = Math.min(recentAppearances, recentTeamGames);
        long previous = Math.min(previousAppearances, previousTeamGames);
        /*
            0.7×(recent/recentTeamGames) + 0.3×(previous/previousTeamGames)를 통분한 분자·분모다.
            나눗셈을 마지막 한 번으로 미뤄 중간 내림 오차를 만들지 않는다
         */
        long numerator = Math.addExact(
                Math.multiplyExact(Math.multiplyExact(7L, recent), previousTeamGames),
                Math.multiplyExact(Math.multiplyExact(3L, previous), recentTeamGames));
        long denominator = Math.multiplyExact(Math.multiplyExact(10L, recentTeamGames), previousTeamGames);
        return Math.floorDiv(Math.multiplyExact(numerator, PPM_DENOMINATOR), denominator);
    }

    /**
     * 초기 q₀ = {@code floor(D × E[S]₀milli × 1,000,000 / (1,000 × p₀))}.
     * <p>
     * 상장 공식의 팀 경기당 기대 배당 {@code D × E[S]₀}를 출전율 p₀로 나눠 "출전했을 때"의 배당으로 바꾼다.
     * q₀는 저장하지 않고 필요할 때 이 식으로 다시 계산한다.
     * <b>호출하는 곳</b> — {@code ValueTradingCycleService.loadForecasts}(p₀가 양수인 선수만).
     *
     * @param dividendUnit 배당 단가 D(unit/점)
     * @param es0Milli E[S]₀ × 1,000
     * @param participationPpm 양수 p₀(ppm)
     * @return q₀(주당 unit)
     */
    public long initialPlayingDividendUnit(long dividendUnit, long es0Milli, long participationPpm) {
        if (participationPpm <= 0L) {
            throw new IllegalArgumentException("participationPpm must be positive");
        }
        return Math.floorDiv(
                Math.multiplyExact(Math.multiplyExact(dividendUnit, es0Milli), PPM_DENOMINATOR),
                Math.multiplyExact(1_000L, participationPpm));
    }

    /**
     * 출전 여부 관측으로 p를 갱신한다: {@code floor((p×(10,000−αp) + I×αp) / 10,000)}.
     * <p>
     * 지수이동평균(EMA)이다 — 기존 값에 (1−αp), 이번 관측(출전 100%·결장 0%)에 αp만큼 가중치를 준다. 호출: {@link #fold}.
     *
     * @param participationPpm 기존 p(ppm)
     * @param appeared minutes>0이면 참, 확정 결장이면 거짓
     * @param alphaPBp p 반영률(bp)
     * @return 갱신된 p(ppm)
     */
    public long updateParticipationPpm(long participationPpm, boolean appeared, int alphaPBp) {
        long indicatorPpm = appeared ? PPM_DENOMINATOR : 0L;
        return Math.floorDiv(
                Math.addExact(
                        Math.multiplyExact(participationPpm, BP_DENOMINATOR - alphaPBp),
                        Math.multiplyExact(indicatorPpm, alphaPBp)),
                BP_DENOMINATOR);
    }

    /**
     * 출전 경기의 관측 q = {@code floor(S milli × D / 1,000)}. {@code w}를 곱하지 않는다.
     * <p>
     * 실제 배당 {@code S×D×w}에서 상대 난이도 w를 뺀 값이다(FORMULAS §9). 호출: {@link #fold}.
     *
     * @param statScoreMilli 경기 S × 1,000
     * @param dividendUnit 배당 단가 D
     * @return 관측 q(주당 unit)
     */
    public long observedPlayingDividendUnit(long statScoreMilli, long dividendUnit) {
        return Math.floorDiv(Math.multiplyExact(statScoreMilli, dividendUnit), 1_000L);
    }

    /**
     * 출전 경기 관측으로 q를 갱신한다: {@code floor((q×(10,000−αq) + 관측q×αq) / 10,000)}.
     * <p>
     * p와 같은 EMA지만 출전한 경기에서만 부른다. 결장 경기는 q를 그대로 둔다. 호출: {@link #fold}.
     *
     * @param playingDividendUnit 기존 q
     * @param observedUnit 이번 경기 관측 q
     * @param alphaQBp q 반영률(bp)
     * @return 갱신된 q
     */
    public long updatePlayingDividendUnit(long playingDividendUnit, long observedUnit, int alphaQBp) {
        return Math.floorDiv(
                Math.addExact(
                        Math.multiplyExact(playingDividendUnit, BP_DENOMINATOR - alphaQBp),
                        Math.multiplyExact(observedUnit, alphaQBp)),
                BP_DENOMINATOR);
    }

    /**
     * 팀 경기당 주당 배당 전망 μ = {@code floor(p × q / 1,000,000)}.
     * <p>
     * "출전할 확률 × 출전하면 받을 배당"이다. 호출: {@link #fold}(마지막에 한 번).
     *
     * @param participationPpm p(ppm)
     * @param playingDividendUnit q(주당 unit)
     * @return μ(주당 unit)
     */
    public long expectedDividendUnit(long participationPpm, long playingDividendUnit) {
        return Math.floorDiv(Math.multiplyExact(participationPpm, playingDividendUnit), PPM_DENOMINATOR);
    }

    /**
     * 평가가 F = {@code floor(μ × 10,000 / (1,000 × r))}.
     * <p>
     * 경기마다 μ를 받는 주식이 수익률 r(20bp)을 내려면 얼마여야 하는지다. 분모의 1,000은 unit → pt 환산이다.
     * 호출: {@link #fold}.
     *
     * @param expectedDividendUnit μ(주당 unit)
     * @param requiredYieldBp 평가 수익률 r(bp)
     * @return F(pt)
     */
    public long fairValuePt(long expectedDividendUnit, int requiredYieldBp) {
        return Math.floorDiv(
                Math.multiplyExact(expectedDividendUnit, BP_DENOMINATOR),
                Math.multiplyExact(1_000L, requiredYieldBp));
    }

    /**
     * 초기값에서 시작해 검증된 FT 관측을 경기 시간순으로 접는다.
     * <p>
     * 같은 입력이면 같은 결과다 — 정정은 해당 관측을 바꿔 넣고 처음부터 다시 접으면 된다.
     * p₀=0이면 첫 출전 경기의 관측 q를 초기 q로 삼고 p를 αp로 시작하며, 그 경기를 EMA에 다시 넣지 않는다.
     * 그 전의 결장은 p=0을 유지한다.
     * <p>
     * <b>호출하는 곳</b> — {@code ValueTradingCycleService.loadForecasts}(틱마다, 선수·αp·αq 조합당 한 번).
     * <b>흐름</b>
     * <ol>
     *   <li>관측을 킥오프 시각·경기 ID 순으로 정렬한다.</li>
     *   <li>p₀가 없으면 기준값 부족으로 끝낸다.</li>
     *   <li>관측마다 p를 갱신하고, 출전한 경기면 q도 갱신한다(p₀=0이면 첫 출전을 기다린다).</li>
     *   <li>q가 끝까지 없으면 기준값 부족, 있으면 μ·F를 계산해 돌려준다.</li>
     * </ol>
     *
     * @param initialParticipationPpm p₀(ppm). 자료가 없으면 {@code null}
     * @param initialPlayingDividendUnit q₀. p₀가 0이거나 없으면 {@code null}
     * @param dividendUnit 배당 단가 D
     * @param observationList 검증된 FT 관측(순서 무관)
     * @param alphaPBp p 반영률(bp)
     * @param alphaQBp q 반영률(bp)
     * @return 최신 전망
     */
    public Forecast fold(Long initialParticipationPpm, Long initialPlayingDividendUnit, long dividendUnit,
                         List<Observation> observationList, int alphaPBp, int alphaQBp) {
        // EMA는 순서에 따라 결과가 달라지므로, 입력 순서와 무관하게 경기 시간순(같으면 ID순)으로 고정한다.
        List<Observation> orderedList = observationList.stream()
                .sorted(Comparator.comparing(Observation::kickoffAt).thenComparingLong(Observation::fixtureId))
                .toList();
        Long lastFixtureId = orderedList.isEmpty() ? null : orderedList.getLast().fixtureId();
        if (initialParticipationPpm == null) {
            return Forecast.insufficient(orderedList.size(), lastFixtureId);
        }

        long participationPpm = initialParticipationPpm;
        // q가 null이면 "아직 출전 시 배당을 모른다"는 뜻이다 — p₀=0이라 q₀를 계산할 수 없었던 경우.
        Long playingDividendUnit = initialParticipationPpm > 0L ? initialPlayingDividendUnit : null;
        for (Observation observation : orderedList) {
            boolean appeared = observation.minutes() > 0;

            // p₀=0 복구: 첫 출전 경기가 초기 q가 되고, 그 경기는 EMA에 다시 넣지 않는다.
            if (playingDividendUnit == null) {
                if (appeared) {
                    playingDividendUnit = observedPlayingDividendUnit(observation.statScoreMilli(), dividendUnit);
                    participationPpm = Math.multiplyExact((long) alphaPBp, PPM_PER_BP);
                }
                continue;
            }

            participationPpm = updateParticipationPpm(participationPpm, appeared, alphaPBp);
            if (appeared) {
                playingDividendUnit = updatePlayingDividendUnit(playingDividendUnit,
                        observedPlayingDividendUnit(observation.statScoreMilli(), dividendUnit), alphaQBp);
            }
        }

        if (playingDividendUnit == null) {
            return Forecast.insufficient(orderedList.size(), lastFixtureId);
        }
        long expectedUnit = expectedDividendUnit(participationPpm, playingDividendUnit);
        return new Forecast(true, participationPpm, playingDividendUnit, expectedUnit,
                fairValuePt(expectedUnit, REQUIRED_YIELD_BP), orderedList.size(), lastFixtureId);
    }

}
