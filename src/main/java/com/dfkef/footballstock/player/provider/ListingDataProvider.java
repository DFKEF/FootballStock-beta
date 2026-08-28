package com.dfkef.footballstock.player.provider;

import java.time.LocalDate;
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
     * @return 선수 이름·사진·최근 시즌 팀·포지션
     */
    PlayerListingInfo fetchPlayerListingInfo(long externalPlayerId);

    /**
     * 팀 하나의 카탈로그 정보를 가져온다 — {@code /teams?id}.
     * <p>
     * TODO 15단계: 선수 시즌 통계에 등장한 {@code team.id}마다 호출한다. 이미
     * {@code team} 표에 있으면 호출하지 않는다.
     *
     * @param apiFootballTeamId API-Football {@code team.id}
     * @return 팀 이름과 국가대표팀 여부
     */
    TeamInfo fetchTeam(long apiFootballTeamId);

    /**
     * 선수의 이적 이력 전체를 가져온다 — {@code /transfers?player}.
     * <p>
     * TODO 15단계: 시즌 필터가 없으므로 전 커리어가 온다. 호출부가 시즌 범위로 자른다.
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
     * TODO 15단계: {@code status}·{@code from}·{@code to}를 <b>쿼리로 걸지 않는다.</b>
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
     * TODO 15단계: 응답의 {@code seasons[]}에서 <b>{@code year == seasonYear}인 원소를
     * 직접 골라야 한다.</b> API가 해당 시즌만 주든 전체 시즌 배열을 주든 같게 동작하도록
     * 앱에서 확정한다.
     *
     * @param seasonYear 시즌 시작 연도
     * @return 대회별 시즌 달력. 호출부가 포함 대회로 걸러 시즌 범위를 만든다
     */
    List<CompetitionCalendar> fetchSeasonCalendar(int seasonYear);

    /** 관리자 상장 확인 화면에 표시할 선수 정보. */
    record PlayerListingInfo(
            long externalPlayerId,
            String name,
            String photoUrl,
            String team,
            String position
    ) {
    }

    /**
     * 팀 카탈로그 한 건 — {@code /teams?id} 응답의 {@code team}에 대응한다.
     *
     * @param apiFootballTeamId {@code team.id}
     * @param name              {@code team.name}
     * @param national          {@code team.national} — 국가대표팀 여부
     */
    record TeamInfo(long apiFootballTeamId, String name, boolean national) {
    }

    /**
     * 이적 기록 한 건 — {@code /transfers} 응답의 {@code transfers[]}에 대응한다.
     * <p>
     * 시각 정보가 없고 날짜뿐이다. 그래서 이적 당일 경기의 귀속은 규칙으로 정해야 하며,
     * 우리 규칙은 <b>새 팀({@code teamInId})에 귀속</b>이다 — 케인이 이적일인
     * 2023-08-12 바이에른 슈퍼컵에 실제로 출전했다.
     *
     * @param date      이적 날짜
     * @param teamOutId 떠난 팀 {@code teams.out.id} — 시즌 첫 구간의 소속팀을 여기서 얻는다
     * @param teamInId  합류한 팀 {@code teams.in.id}
     */
    record TransferRecord(LocalDate date, long teamOutId, long teamInId) {
    }

    /**
     * 팀·시즌 경기 한 건 — 소속 구간 필터와 개수 집계에 필요한 최소 필드만 담는다.
     *
     * @param externalFixtureId {@code fixture.id} — 두 소속 구간에 같은 경기가 겹칠 수 있어
     *                          중복 제거 키로 쓴다
     * @param kickoffDate       {@code fixture.date}의 날짜 — 소속 구간 판정에 쓴다
     * @param leagueId          {@code league.id} — 대회 분류 조회 키
     * @param statusShort       {@code fixture.status.short} — {@code FT}·{@code AET}·{@code PEN}만 센다
     */
    record TeamSeasonFixture(long externalFixtureId, LocalDate kickoffDate,
                             long leagueId, String statusShort) {
    }

    /**
     * 대회 하나의 시즌 달력 — {@code /leagues} 응답에서 해당 시즌 원소만 뽑은 결과.
     *
     * @param leagueId  {@code league.id}
     * @param startDate {@code seasons[].start}
     * @param endDate   {@code seasons[].end}
     */
    record CompetitionCalendar(long leagueId, LocalDate startDate, LocalDate endDate) {
    }
}
