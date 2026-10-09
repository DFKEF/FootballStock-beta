package com.dfkef.footballstock.player.provider;

import com.dfkef.footballstock.player.provider.dto.AssociationCoefficient;
import java.util.List;

/**
 * UEFA 국가계수 검증·캘리브레이션용 소스 추상화(D41).
 * <p>
 * Opta를 런타임 리그 강도 소스로 채택한 뒤에도 비교 harness를 재현할 수 있도록
 * 유지한다. 이 provider의 응답은 {@code league_ranking_support_snapshot} 런타임 임포트
 * 경로에 직접 저장하지 않는다.
 * <p>
 * <b>구현체</b> — {@code RankingIUefaCoefficientProvider}. 현재 운영 코드에서 호출하는 곳은 없다.
 */
public interface AssociationCoefficientProvider {

    /**
     * provider를 식별하는 안정적인 키를 반환한다.
     *
     * @return provider 식별 키 (예: {@code "RANKINGIUEFA"})
     */
    String providerKey();

    /**
     * 해당 연도의 국가별 5년 계수 응답을 가져온다.
     *
     * @param baseYear 계수 확정 기준 연도 (예: 2022 = 2021/22 시즌 종료 시점)
     * @return 협회별 원본 계수 목록
     */
    List<AssociationCoefficient> fetchByBaseYear(int baseYear);

}
