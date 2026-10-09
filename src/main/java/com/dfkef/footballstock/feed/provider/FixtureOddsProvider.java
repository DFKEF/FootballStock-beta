package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import java.util.Optional;

/**
 * <h2>킥오프 전 1X2 배당률 공급자의 공통 계약</h2>
 *
 * <p><strong>사용 목적</strong><br>
 * 배당 공식 {@code S × D × w}의 난이도 가중치 {@code w}를 계산할 배당률을 공급한다.</p>
 *
 * <p><strong>공통 계약</strong><br>
 * 각 구현체는 배당률 출처를 구분할 식별 키를 제공한다.<br>
 * 자동 조회를 지원하는 구현체는 {@link #fetchPreKickoff(Fixture)}도 구현한다.</p>
 *
 * <p><strong>저장 규칙</strong><br>
 * 사용한 공급자 키는 {@code Fixture.oddsSource}에 기록한다.<br>
 * 리플레이 등 일반 배당률은 킥오프 전에만 저장한다.<br>
 * API-Football은 프리매치 배당률을 FT에도 제공하므로 종료 복구 시점의 저장을 허용한다.<br>
 * 관리자가 확인해 넣는 수기 배당률도 킥오프 뒤 저장을 허용한다({@code Fixture.snapshotOdds}).</p>
 *
 * <p><strong>쓰는 곳</strong><br>
 * {@code APIbasedSyncService}가 모든 구현을 {@code List}로 받아 {@code @Order} 순서대로 {@code fetchPreKickoff}를 부른다.<br>
 * 실제 값을 돌려주는 구현은 현재 {@code ApiFootballFixtureOddsProvider}뿐이다.</p>
 */
public interface FixtureOddsProvider {

    /**
     * 배당률 공급자를 식별하는 안정적인 키를 반환한다.
     *
     * @return odds 출처 식별 키 — {@code Fixture.oddsSource}에 기록
     *         (예: {@code "REPLAY"}, {@code "MANUAL"}, {@code "API_FOOTBALL"}, {@code "ELO_FALLBACK"})
     */
    String providerKey();

    /**
     * <h4>API 경기의 킥오프 전 배당률을 가져온다.</h4>
     *
     * <p>현재는 API-Football 구현만 이 메서드에서 외부 API를 호출한다.<br>
     * 수기·리플레이 구현은 각 경기 등록 경로에서 직접 배당률을 저장한다.<br>
     * 자동 조회를 지원하지 않는 구현체는 기본값인 빈 값을 반환한다.</p>
     *
     * @param fixture odds를 받을 내부 경기
     * @return 킥오프 전 odds. 이 소스가 제공하지 않으면 empty
     */
    default Optional<OddsQuote> fetchPreKickoff(Fixture fixture) {
        return Optional.empty();
    }
}
