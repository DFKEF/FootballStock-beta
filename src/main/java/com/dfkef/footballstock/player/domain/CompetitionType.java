package com.dfkef.footballstock.player.domain;

/**
 * 과거 경기의 대회 유형 (D41) — 리그 강도 계수 {@code c}를 고르는 분기 기준.
 * <p>
 * 상장 시 E[S]₀ 산정에만 쓰인다. 실제 경기 배당(S × D × w)은 대회 이름으로
 * 배수를 주지 않으므로(D36) 이 enum이 등장하지 않는다.
 * <p>
 * {@code c} 산정 규칙은 세 갈래다:
 * <ul>
 *   <li>{@link #DOMESTIC_LEAGUE} — 해당 API-Football {@code league.id}의 multiplier 사용
 *   <li>국내 컵 3종 — 같은 팀·시즌의 국내 리그 multiplier <b>×</b> 대회 factor
 *   <li>UEFA 대회 4종, 비UEFA 대륙 대항전 5종, FIFA 클럽월드컵 — 리그 강도를 무시하고
 *       대회 factor <b>만</b> 사용 (챔스는 어느 나라 팀이 나오든 챔스라는 판단, D41)
 * </ul>
 * 잉글랜드 매핑: {@code DOMESTIC_SUPER_CUP} = Community Shield,
 * {@code DOMESTIC_CUP_PRIMARY} = FA Cup, {@code DOMESTIC_CUP_SECONDARY} = EFL Cup.
 * <p>
 * <b>쓰는 곳</b> — {@code ListingService}가 분류 행에서 이 값을 읽고, {@code HistoricalScoreNormalizer.coefficientFor}가 분기한다.
 * 대회 factor는 {@code market_config}에서 이 상수 이름({@code name()})을 키로 읽는다.
 */
public enum CompetitionType {

    /** 국내 리그. 1부·2부를 구분하지 않고 해당 리그 자체 multiplier를 적용한다. */
    DOMESTIC_LEAGUE,

    /** 국내 슈퍼컵 (MVP 초기 factor 1.00). */
    DOMESTIC_SUPER_CUP,

    /** 국내 최상위 컵 (MVP 초기 factor 0.90). */
    DOMESTIC_CUP_PRIMARY,

    /** 국내 2순위 컵 (MVP 초기 factor 0.85). */
    DOMESTIC_CUP_SECONDARY,

    /** UEFA 챔피언스리그 (MVP 초기 factor 1.10). */
    UEFA_CHAMPIONS_LEAGUE,

    /** UEFA 슈퍼컵 (MVP 초기 factor 1.00). 국내 리그 강도를 곱하지 않는다. */
    UEFA_SUPER_CUP,

    /** UEFA 유로파리그 (MVP 초기 factor 0.95). */
    UEFA_EUROPA_LEAGUE,

    /** UEFA 컨퍼런스리그 (MVP 초기 factor 0.90). */
    UEFA_CONFERENCE_LEAGUE,

    /** CONMEBOL 리베르타도레스 (MVP 초기 factor 0.95). */
    CONMEBOL_LIBERTADORES,

    /** AFC 챔피언스리그 (MVP 초기 factor 0.85). */
    AFC_CHAMPIONS_LEAGUE,

    /** CAF 챔피언스리그 (MVP 초기 factor 0.80). */
    CAF_CHAMPIONS_LEAGUE,

    /** CONCACAF 챔피언스컵 (MVP 초기 factor 0.80). */
    CONCACAF_CHAMPIONS_CUP,

    /** OFC 챔피언스리그 (MVP 초기 factor 0.45). */
    OFC_CHAMPIONS_LEAGUE,

    /**
     * FIFA 클럽월드컵 (MVP 초기 factor 0.95).
     * <p>
     * 대륙 대항전이 아니라 각 대륙 챔피언이 모이는 대회라 참가 팀 수가 적다.
     * 4년에 한 번 열리므로 대회가 끝날 때마다 그 판 구성으로 factor를 다시 본다.
     */
    FIFA_CLUB_WORLD_CUP,

    /**
     * E[S]₀ 산정에서 <b>의도적으로 제외</b>하는 대회 — 클럽 친선전 등.
     * <p>
     * 분류 행이 <b>없는</b> 것과 이 값은 다른 상태다:
     * <ul>
     *   <li>행 없음 — 아직 사람이 판단하지 않은 대회. 상장 계산에서 제외하고 관리자에게 경고한다.
     *       제외 후 두 시즌을 계산할 자료가 부족하면 상장을 실패시킨다.
     *   <li>이 값 — 사람이 보고 내린 제외 결정. 정상적으로 건너뛴다
     * </ul>
     * 제외를 부재로 표현하면 "빠뜨림"과 구분할 수 없어서, 제외도 데이터로 기록한다.
     * <p>
     * <b>분자와 분모 양쪽에서</b> 같은 분류로 걸러야 한다 — 선수 시즌 조각의 친선전을
     * {@code ΣS*}에서 빼면서 팀 fixture의 친선전을 분모에 남기면 범위가 어긋난다.
     * <p>
     * 실측 1호: 클럽 친선전 {@code league.id = 667} (Friendlies Clubs).
     * 케인 2023/24 응답의 토트넘 프리시즌 조각이 여기 해당한다.
     * <p>
     * 이 값이 {@code HistoricalScoreNormalizer.coefficientFor}까지 도달하면
     * 상위 필터가 누락된 버그다.
     */
    EXCLUDED_FROM_ES0
}
