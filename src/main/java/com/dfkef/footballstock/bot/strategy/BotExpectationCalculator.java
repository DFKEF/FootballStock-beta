package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.dto.BotSnapshotData.ExpectationInput;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.ExpectationHistory;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.SettledExpectationInput;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.NewsExpectationInput;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 봇의 경기 관측과 기대치 EWMA 계산을 담당한다.
 * <p>
 * <b>왜 있나</b> — Value 봇의 기존 공정가는 {@code 상장가 × E[s]}다(FORMULAS §6). E[s]는 정산이 끝난 경기 실적과
 * 부상·출전 정지·복귀 뉴스로 "상장 때 기대(1.0)보다 지금 얼마나 더·덜 기대하는가"를 나타내는 상대 기대치다.
 * 계산을 DB와 떼어 순수 함수로 두어, 같은 이력이면 언제 다시 접어도 같은 값이 나오게 한다(리플레이 결정론, D31).
 * <p>
 * 모든 값은 ×1,000 정수이고 나눗셈은 내림이다.
 * <b>호출하는 곳</b> — {@code BotContextFactory.loadEsRelativeMilliMap}.
 * <b>쓰는 곳</b> — 결과는 {@code TickSnapshot.esRelativeMilliMap} → {@code BotContext.esRelativeMilli}를 거쳐
 * {@code ValueInvestorStrategy.evaluate}의 공정가 계산에 들어간다.
 */
@Component
public class BotExpectationCalculator {

    private static final long INITIAL_ES_RELATIVE_MILLI = 1_000L;  // 상장 시점 상대 기대치 E[s] = 1.0
    private static final long MIN_ES_RELATIVE_MILLI = 200L;  // E[s] 하한 0.2

    /**
     * 뉴스는 그 뒤 첫 정산 경기에서 만료되므로, 마지막 정산 경기 뒤 뉴스만 곱한다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>정산 경기마다 관측값 {@code s_obs = S × w ÷ E[S]₀}를 구하고, 뉴스와 함께 시각 → 경기 먼저 → ID 순으로 정렬한다.</li>
     *   <li>뒤에서부터 훑어, 뒤에 정산 경기가 있는 뉴스를 만료로 표시한다.</li>
     *   <li>E[s] = 1.0에서 시작해 경기면 {@code E[s] + (s_obs − E[s]) × α}, 만료되지 않은 뉴스면 {@code E[s] × 뉴스 계수}를 적용하고, 매번 하한 0.2로 자른다.</li>
     * </ol>
     * <b>호출하는 곳</b> — {@code BotContextFactory.loadEsRelativeMilliMap}.
     *
     * @param input 상장 기대치 ×1,000과 뉴스 계수
     * @param payoutHistoryList Factory가 DB 조회 후 값으로 옮긴 정산 경기 이력
     * @param newsHistoryList Factory가 DB 조회 후 값으로 옮긴 활성 뉴스 이력
     * @param alphaBp 경기 관측값 반영률(BP)
     * @return 경기·뉴스를 시간순으로 반영한 상대 기대치 ×1,000
     */
    public long calculateRelativeExpectationMilli(
            ExpectationInput input,
            List<SettledExpectationInput> payoutHistoryList,
            List<NewsExpectationInput> newsHistoryList,
            int alphaBp
    ) {
        /*
            1단계: 정산 경기와 뉴스를 한 목록으로 합쳐 시간순으로 줄 세운다.
                  경기는 관측값 s_obs = S × w ÷ E[S]₀로 바꿔 담는다.
                  EWMA는 순서에 따라 결과가 달라지므로 시각 → 경기 먼저 → ID 순으로 고정한다
         */
        List<ExpectationHistory> historyList = new ArrayList<>();
        for (SettledExpectationInput payoutHistory : payoutHistoryList) {
            long statScoreMilli = payoutHistory.statScoreMilli();
            long difficultyWeightMilli = payoutHistory.difficultyWeightMilli();
            long observedSMilli = observedSMilli(
                    statScoreMilli, difficultyWeightMilli, input.es0BaselineMilli());
            historyList.add(ExpectationHistory.match(
                    Objects.requireNonNull(payoutHistory.kickoffAt(), "settled payout kickoffAt is required"),
                    payoutHistory.payoutId(),
                    observedSMilli));
        }
        for (NewsExpectationInput newsHistory : newsHistoryList) {
            historyList.add(ExpectationHistory.news(
                    Objects.requireNonNull(newsHistory.receivedAt(), "news receivedAt is required"),
                    newsHistory.eventId(),
                    newsHistory.eventType()));
        }
        // 같은 시각이면 경기(0)가 뉴스(1)보다 먼저다.
        historyList.sort(Comparator.comparing(ExpectationHistory::occurredAt)
                .thenComparing(history -> history.isMatch() ? 0 : 1)
                .thenComparing(ExpectationHistory::id));

        /*
            2단계: 뒤에서부터 훑어 만료된 뉴스를 표시한다.
                  뉴스 계수는 그 뒤 첫 정산 경기에서 만료된다 — 실측(경기 EWMA)이 나오면 뉴스로 한 추정을 대체한다(BOT-DESIGN §1).
                  그래서 자기보다 뒤에 정산 경기가 하나라도 있는 뉴스는 곱하지 않는다
         */
        Set<Long> expiredNewsEventIdSet = new HashSet<>();
        // 지금 보는 항목보다 뒤(더 늦은 시각)에 정산 경기가 있었는지.
        boolean hasLaterSettledMatch = false;
        for (int index = historyList.size() - 1; index >= 0; index--) {
            ExpectationHistory history = historyList.get(index);
            if (history.isMatch()) {
                hasLaterSettledMatch = true;
            } else if (hasLaterSettledMatch) {
                expiredNewsEventIdSet.add(history.id());
            }
        }

        /*
            3단계: E[s] = 1.0에서 시작해 시간순으로 한 건씩 반영한다.
                  경기는 E[s] + (s_obs − E[s]) × α, 만료되지 않은 뉴스는 E[s] × 뉴스 계수다.
                  매번 하한 0.2로 자른다 — 출력이 아니라 E[s] 자체를 잘라야 하락분이 안에 숨어 쌓이지 않는다
         */
        long esRelativeMilli = INITIAL_ES_RELATIVE_MILLI;
        for (ExpectationHistory history : historyList) {
            if (history.isMatch()) {
                esRelativeMilli = Math.max(MIN_ES_RELATIVE_MILLI,
                        updateEsMilli(
                                esRelativeMilli, history.observedSMilli(), alphaBp));
            } else if (!expiredNewsEventIdSet.contains(history.id())) {
                esRelativeMilli = Math.max(MIN_ES_RELATIVE_MILLI,
                        applyNewsFactorMilli(
                                esRelativeMilli, input.newsFactorMilli().forEvent(history.eventType())));
            }
        }
        return esRelativeMilli;
    }


    /**
     * 이번 경기의 가중 스탯을 상장 시점 기대치와 비교해 관측값을 계산한다.
     * <p>
     * {@code s_obs = S × w ÷ E[S]₀}. 1,000(=1.0)이면 상장 때 기대한 만큼 해낸 경기다. 호출: {@link #calculateRelativeExpectationMilli}(정산 경기마다).
     *
     * @param statScoreMilli 경기 스탯 점수 × 1,000
     * @param weightMilli 상대 난이도 가중치 × 1,000
     * @param es0Milli 상장 시점의 기준 기대치 × 1,000
     * @return 난이도를 반영한 관측값 × 1,000
     */
    public long observedSMilli(long statScoreMilli, long weightMilli, long es0Milli) {
        return Math.floorDiv(Math.multiplyExact(statScoreMilli, weightMilli), es0Milli);
    }

    /**
     * 기존 기대치에서 새 관측값 방향으로 {@code alphaBp} 비율만큼 이동한다.
     * <p>
     * {@code E[s] + (s_obs − E[s]) × α ÷ 10,000}. 관측이 기대보다 높으면 올라가고 낮으면 내려간다.
     * 하한 0.2 자르기는 호출부가 한다. 호출: {@link #calculateRelativeExpectationMilli}.
     *
     * @param esMilli 기존 상대 기대치 × 1,000
     * @param sObsMilli 이번 경기 관측값 × 1,000
     * @param alphaBp 새 관측값 반영률. 10,000BP가 100%
     * @return 갱신된 상대 기대치 × 1,000
     */
    public long updateEsMilli(long esMilli, long sObsMilli, int alphaBp) {
        // 기대 대비 차이 = 관측 − 기대. 음수면 기대보다 못한 경기다.
        long surpriseMilli = Math.subtractExact(sObsMilli, esMilli);
        long adjustmentMilli = Math.floorDiv(Math.multiplyExact(surpriseMilli, alphaBp), 10_000L);

        return Math.addExact(esMilli, adjustmentMilli);
    }

    /**
     * 상대 기대치에 부상·복귀 같은 뉴스 계수를 곱한다.
     * <p>
     * {@code E[s] × 계수 ÷ 1,000}. 예: 부상 계수 900이면 10% 깎이고, 복귀 1,050이면 5% 오른다.
     * 하한 0.2 자르기는 호출부가 한다. 호출: {@link #calculateRelativeExpectationMilli}(만료되지 않은 뉴스).
     *
     * @param esMilli 뉴스 반영 전 상대 기대치 × 1,000
     * @param newsFactorMilli 뉴스 종류별 배율 × 1,000
     * @return 뉴스 반영 뒤 상대 기대치 × 1,000
     */
    public long applyNewsFactorMilli(long esMilli, long newsFactorMilli) {
        return Math.floorDiv(Math.multiplyExact(esMilli, newsFactorMilli), 1_000L);
    }
}
