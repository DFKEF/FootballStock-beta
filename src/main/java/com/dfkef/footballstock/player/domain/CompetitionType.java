package com.dfkef.footballstock.player.domain;

/**
 * 과거 경기의 대회 유형 (D41) — 리그 강도 계수 {@code c}를 고르는 분기 기준.
 * <p>
 * 상장 시 E[S]₀ 산정에만 쓰인다. 실제 경기 배당(S × D × w)은 대회 이름으로
 * 배수를 주지 않으므로(D36) 이 enum이 등장하지 않는다.
 * <p>
 * {@code c} 산정 규칙은 세 갈래다:
 * <ul>
 *   <li>{@link #DOMESTIC_LEAGUE} — 그 시즌 국가의 리그 multiplier를 그대로 사용
 *   <li>국내 컵 3종 — 리그 multiplier <b>×</b> 대회 factor
 *   <li>UEFA 대회 3종 — 국가계수를 무시하고 대회 factor <b>만</b> 사용
 *       (챔스는 어느 나라 팀이 나오든 챔스라는 판단, D41)
 * </ul>
 * 잉글랜드 매핑: {@code DOMESTIC_SUPER_CUP} = Community Shield,
 * {@code DOMESTIC_CUP_PRIMARY} = FA Cup, {@code DOMESTIC_CUP_SECONDARY} = EFL Cup.
 */
public enum CompetitionType {

    /** 국내 1부 리그. factor 없이 리그 multiplier만 적용한다. */
    DOMESTIC_LEAGUE,

    /** 국내 슈퍼컵 (MVP 초기 factor 1.00). */
    DOMESTIC_SUPER_CUP,

    /** 국내 최상위 컵 (MVP 초기 factor 0.90). */
    DOMESTIC_CUP_PRIMARY,

    /** 국내 2순위 컵 (MVP 초기 factor 0.85). */
    DOMESTIC_CUP_SECONDARY,

    /** UEFA 챔피언스리그 (MVP 초기 factor 1.10). */
    UEFA_CHAMPIONS_LEAGUE,

    /** UEFA 유로파리그 (MVP 초기 factor 0.95). */
    UEFA_EUROPA_LEAGUE,

    /** UEFA 컨퍼런스리그 (MVP 초기 factor 0.90). */
    UEFA_CONFERENCE_LEAGUE
}
