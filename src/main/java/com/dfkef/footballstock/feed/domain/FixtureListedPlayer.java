package com.dfkef.footballstock.feed.domain;

import com.dfkef.footballstock.player.domain.MatchSide;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 그 경기의 배당 대상 상장 선수 명단 (테이블 {@code fixture_listed_player}).
 * <p>
 * 배당 대상은 "이벤트에 등장했는가"가 아니라 "이 경기의 대상이었는가"로 정해야 한다.
 * 90분 뛰고 골·도움이 없는 선수와 결장자는 둘 다 이벤트가 0건이라 이벤트만으로는
 * 구분되지 않는다. 그래서 대상 명단을 미리 확정해 저장하고, FT 스탯에 없는 선수는
 * 이 명단을 근거로 0분·0골·0도움 행을 만든다 (D26 — 결장은 0점으로 포함).
 * <p>
 * <b>명단을 외부 API 응답에서 뽑지 않는다</b> (2026-08-16 확정).
 * {@code /players/squads}는 U23 선수가 섞여 들어온 실측이 있어 기각했고,
 * {@code /fixtures/lineups}는 선발·교체만 주므로 명단에서 아예 빠진 상장 선수를
 * 잡지 못한다. 결장 사실 자체가 응답에 없는 것이 문제라 더 파싱해도 해결되지 않는다.
 * <p>
 * <b>생성 시점은 소스마다 다르다</b> — API-Football은 현재 소속 팀과 지원 일정을
 * 대조해 그 경기에 해당하는 상장 선수만 넣고, 리플레이는 픽스처 JSON의 {@code stats}
 * 명단으로 만들며, 수기는 관리자가 입력한다.
 * <p>
 * 연관관계 매핑 대신 스칼라 ID를 쓴다 — {@code PlayerMatchStat}과 같은 이유로,
 * 이 행에서 {@code Fixture}·{@code Player} 객체로 타고 갈 일이 없다.
 * <p>
 * <b>만드는 곳</b> — {@code FixtureRosterService}(자동 동기화·리플레이 준비·관리자 명단 입력),
 * {@code FixtureSettlementService.supplementPlayer}(종료 뒤 누락 선수 한 명 보완).
 * <b>읽는 곳</b> — {@code StatIngestService}(결장 행·홈원정), {@code EventIngestService.onFullTime}(보유량 스냅샷 대상),
 * {@code FixtureSettlementService.settleFixture}(지급 대상), {@code APIbasedSyncService}(사전 확인·예정 경기 명단 재정리),
 * {@code FixtureRepository.findTodayHoldingFixtureRows}(오늘 보유 선수 경기 화면).
 */
@Entity
@Table(name = "fixture_listed_player")
@IdClass(FixtureListedPlayerId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FixtureListedPlayer {

    @Id
    @Column(name = "fixture_id")
    private Long fixtureId;

    @Id
    @Column(name = "player_id")
    private Long playerId;

    /**
     * 그 경기에서 뛰는 쪽. 결장 행도 홈·원정 {@code w} 중 어느 쪽인지 고를 수 있도록
     * 명단 단계에서 박제한다 (D36).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "team_side", nullable = false)
    private MatchSide teamSide;

    /** 그 경기 당시 소속 팀의 provider 번호. 봇의 "상대 팀 골" 판정 기준이다. */
    @Column(name = "external_team_id", nullable = false)
    private Long externalTeamId;

    @Builder
    private FixtureListedPlayer(Long fixtureId, Long playerId,
                                MatchSide teamSide, Long externalTeamId) {
        this.fixtureId = fixtureId;
        this.playerId = playerId;
        this.teamSide = teamSide;
        this.externalTeamId = externalTeamId;
    }
}
