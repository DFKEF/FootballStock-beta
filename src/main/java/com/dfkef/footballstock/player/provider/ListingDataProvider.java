package com.dfkef.footballstock.player.provider;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.PlayerListingInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import java.util.List;

/**
 * 상장 백필에 필요한 외부 조회 묶음 — 선수 스탯 외의 나머지 전부.
 * <p>
 * {@link PlayerSeasonStatsProvider}가 선수 시즌 집계를 담당하고, 여기는 그 집계를
 * E[S]₀로 바꾸는 데 필요한 주변 사실을 담당한다: 팀이 국가대표팀인지, 언제 어디로
 * 이적했는지, 그 팀이 그 시즌에 몇 경기를 치렀는지, 대회 시즌이 언제부터 언제까지인지.
 * <p>
 * <b>엔드포인트마다 인터페이스를 쪼개지 않은 이유:</b> 소비자가 {@code ListingService}
 * 하나이고, 네 조회 전부 API-Football 한 소스에서만 온다. {@code FixtureOddsProvider}가
 * 4종으로 갈린 것은 실제로 소스가 4개(API·CSV·수기·Elo)여서였다 — 여기는 그 이유가 없다.
 * <p>
 * <b>결과를 DB에 캐시하지 않는다.</b> 응답은 상장 계산 중 메모리에서 쓰고 버린다.
 * 예외는 {@code team}뿐이다 — {@code national}이 여러 선수에게 반복 쓰이는 안정적인
 * 팀 속성이라 카탈로그로 남긴다. fixture 목록과 시즌 달력을 표로 만드는 것은
 * 호출량이 실제 병목으로 측정된 뒤에 판단한다. 측정 안 된 병목 때문에 배당
 * 생명주기를 가진 {@code fixture} 도메인을 과거 경기 캐시로 겸용하지 않는다.
 * <p>
 * <b>구현체</b> — {@code ApiFootballListingDataProvider}(기본), {@code ManualPlayerDataProvider}(개발자 모드 수동 상장).
 * 상장 메서드가 구현체를 파라미터로 받으므로, 같은 계산 흐름을 외부 API 없이도 돌릴 수 있다.
 */
public interface ListingDataProvider {

    /**
     * provider를 식별하는 안정적인 키를 반환한다.
     *
     * @return 예: {@code "API_FOOTBALL"}
     */
    String providerKey();

    /**
     * 관리자 상장 확인 화면에 표시할 선수 정보를 가져온다.
     *
     * @param externalPlayerId API-Football {@code player.id}
     * @return 선수 이름·사진·확인된 현재 클럽·포지션
     */
    PlayerListingInfo fetchPlayerListingInfo(long externalPlayerId);

    /**
     * 관리자 선택을 현재 후보와 다시 검증한다. 수동 공급자는 준비된 정보만 사용한다.
     * <p>기본 구현은 준비된 팀과 고른 팀이 같은지만 본다. API 공급자는 후보를 다시 조회하도록 재정의한다.
     * @param externalPlayerId 외부 선수 ID
     * @param selectedTeamId 선택한 외부 팀 ID. null이면 자동 판정
     * @return 검증된 선수 표시 정보
     */
    default PlayerListingInfo fetchPlayerListingInfo(long externalPlayerId, Long selectedTeamId) {
        PlayerListingInfo playerInfo = fetchPlayerListingInfo(externalPlayerId);
        if (selectedTeamId != null && !selectedTeamId.equals(playerInfo.externalTeamId())) {
            throw new BusinessException(ErrorCode.INVALID_CURRENT_CLUB);
        }
        return playerInfo;
    }

    /**
     * 팀 하나의 카탈로그 정보를 가져온다 — {@code /teams?id}.
     * <p>
     * 선수 시즌 통계에 등장한 {@code team.id}마다 호출하되, 이미 {@code team} 표에 있으면 호출하지 않는다({@code ListingService.loadTeam}).
     *
     * @param apiFootballTeamId API-Football {@code team.id}
     * @return 팀 이름과 국가대표팀 여부
     */
    TeamInfo fetchTeam(long apiFootballTeamId);

    /**
     * 선수의 이적 이력 전체를 가져온다 — {@code /transfers?player}.
     * <p>
     * 시즌 필터가 없으므로 전 커리어가 온다. 호출부가 시즌 범위로 자른다.
     * 응답 순서를 신뢰하지 말고 {@code date} 오름차순으로 정렬해서 쓴다.
     * {@code type}은 이적료·{@code Loan}·{@code N/A}가 섞여 기간 계산에 쓸 수 없다
     * (퍼거슨 임대 복귀 기록이 {@code N/A}로 온다 — 실측).
     *
     * @param apiFootballPlayerId API-Football {@code player.id}
     * @return 이적 기록 목록. 유스 출신 원클럽 선수는 비어 있을 수 있다
     */
    List<TransferRecord> fetchTransfers(long apiFootballPlayerId);

    /**
     * 팀 하나의 한 시즌 경기 목록을 가져온다 — {@code /fixtures?team&season}.
     * <p>
     * {@code status}·{@code from}·{@code to}를 <b>쿼리로 걸지 않는다.</b>
     * 전부 받아서 호출부가 메모리에서 소속 구간·상태·대회 분류로 거른다.
     * {@code status=FT-AET-PEN} 같은 다중값 문법은 아직 실측되지 않았고
     * (§5.2·§12.4 문서 불일치 기록), 시즌 경계도 API의 {@code season} 배정을
     * 정본으로 삼으므로 날짜 파라미터가 필요 없다.
     *
     * @param apiFootballTeamId API-Football {@code team.id}
     * @param seasonYear        시즌 시작 연도 ({@code 2024} = 2024/25)
     * @return 그 팀·시즌의 경기 목록. 프리시즌 친선전도 섞여 온다
     */
    List<TeamSeasonFixture> fetchTeamSeasonFixtures(long apiFootballTeamId, int seasonYear);

    /**
     * 한 시즌의 대회별 시작·종료일을 가져온다 — {@code /leagues?season}.
     * <p>
     * 응답의 {@code seasons[]}에서 <b>{@code year == seasonYear}인 원소를
     * 직접 골라야 한다.</b> API가 해당 시즌만 주든 전체 시즌 배열을 주든 같게 동작하도록
     * 앱에서 확정한다.
     *
     * @param seasonYear 시즌 시작 연도
     * @return 대회별 시즌 달력. 호출부가 포함 대회로 걸러 시즌 범위를 만든다
     */
    List<CompetitionCalendar> fetchSeasonCalendar(int seasonYear);
}
