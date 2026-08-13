package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;

/**
 * 킥오프 전 1X2 odds 소스 추상화 (D36) — {@link MatchEventProvider}의 odds판.
 * <p>
 * 배당 공식 {@code S × D × w}의 난이도 가중치 {@code w}는 킥오프 전 1X2 odds에서
 * 계산한다(D36). 그 odds가 어디서 오는지를 이 인터페이스가 격리한다 —
 * 소스는 4종이고, 어떤 소스로 스냅샷했는지가 {@code Fixture.oddsSource}에
 * {@link #providerKey()} 값으로 남는다.
 * <p>
 * {@code MatchEventProvider}처럼 얇게 유지한다: 공통 계약은 "식별 키 + 표준 데이터
 * 모양"뿐이고, odds를 얻는 방식(파일 파싱·REST 수신·HTTP 폴링·계산)은 구현체마다
 * 달라서 각자 자기 메서드로 연다. 얻은 odds는 공통적으로
 * {@code FixtureWeightCalculator}로 {@code w}를 계산해 fixture 행에 스냅샷된다 —
 * 스냅샷은 킥오프 전이어야 한다 (D36 소급 조작 차단).
 */
public interface FixtureOddsProvider {

    /**
     * @return odds 출처 식별 키 — {@code Fixture.oddsSource}에 기록
     *         (예: {@code "REPLAY"}, {@code "MANUAL"}, {@code "API_FOOTBALL"}, {@code "ELO_FALLBACK"})
     */
    String providerKey();

    /**
     * 킥오프 전 1X2 decimal odds 한 벌 — 모든 소스가 이 모양으로 정규화된다.
     * <p>
     * 셋 다 × 1,000 고정 스케일 (D22 부동소수점 금지). 예: 배당률 1.57 → {@code 1570}.
     *
     * @param homeWinOddsMilli 홈 승 odds × 1,000
     * @param drawOddsMilli    무승부 odds × 1,000
     * @param awayWinOddsMilli 원정 승 odds × 1,000
     */
    record OddsQuote(long homeWinOddsMilli, long drawOddsMilli, long awayWinOddsMilli) {

        public OddsQuote {
            if (homeWinOddsMilli <= 1_000 || drawOddsMilli <= 1_000 || awayWinOddsMilli <= 1_000) {
                throw new BusinessException(ErrorCode.INVALID_FIXTURE);
            }
        }
    }
}
