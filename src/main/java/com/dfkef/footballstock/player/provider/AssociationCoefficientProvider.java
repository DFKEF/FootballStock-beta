package com.dfkef.footballstock.player.provider;

import java.util.List;

/**
 * 시즌별 UEFA 국가계수 소스 추상화 (D41) — 외부 사이트 결합을 상장 도메인에서 격리한다.
 * <p>
 * feed의 {@code MatchEventProvider}와 수명주기가 다르다: 경기마다가 아니라
 * <b>연도당 1회</b> 호출되고, 결과는 {@code league_strength_snapshot}에 동결된다.
 * 응답 검증(50개국 이상, rank 1 협회 유일성·최대 계수 일치 등)은 여기가 아니라
 * {@code LeagueStrengthSyncService}의 책임 — provider는 가져오기만 한다.
 */
public interface AssociationCoefficientProvider {

    /**
     * provider를 식별하는 안정적인 키를 반환한다.
     *
     * @return provider 식별 키 (예: {@code "RANKINGIUEFA"}) — 스냅샷 {@code source}에 기록
     */
    String providerKey();

    /**
     * 해당 연도의 국가별 5년 계수 응답을 가져온다.
     *
     * @param baseYear 계수 확정 기준 연도 (예: 2022 = 2021/22 시즌 종료 시점)
     * @return 응답 기준 연도·원문 해시·협회별 원본 계수를 묶은 결과
     */
    AssociationCoefficientResponse fetchByBaseYear(int baseYear);

    /**
     * provider 응답의 검증·감사 메타데이터와 협회 목록.
     *
     * @param baseYear 응답 본문에 포함된 기준 연도
     * @param rawResponseHash 응답 원문의 SHA-256 해시
     * @param coefficients 협회별 원본 계수 목록
     */
    record AssociationCoefficientResponse(
            int baseYear,
            String rawResponseHash,
            List<AssociationCoefficient> coefficients
    ) {
        /** 협회 목록을 불변 복사해 provider 응답 스냅샷이 밖에서 바뀌지 않게 한다. */
        public AssociationCoefficientResponse {
            coefficients = List.copyOf(coefficients);
        }
    }

    /**
     * provider가 반환하는 협회 1건 — 계수는 × 1,000 정수 (D22 부동소수점 금지).
     *
     * @param associationName 협회 이름
     * @param rank 해당 기준 연도의 협회 순위
     * @param rawCoefficientMilli 원본 UEFA 5년 계수 × 1,000
     */
    record AssociationCoefficient(String associationName, int rank, long rawCoefficientMilli) {
    }
}
