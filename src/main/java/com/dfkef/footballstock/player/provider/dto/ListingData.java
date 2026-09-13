package com.dfkef.footballstock.player.provider.dto;

import com.dfkef.footballstock.player.provider.ListingDataProvider;
import java.time.LocalDate;

/** ListingDataProvider에서 사용하는 관련 데이터 묶음. */
public final class ListingData {
    private ListingData() {
    }

    /**
     * 관리자 상장 확인 화면에 표시할 외부 선수 정보.
     *
     * @param externalPlayerId API-Football 선수 번호
     * @param name 선수 이름
     * @param photoUrl 선수 사진 주소
     * @param team 현재 팀 이름
     * @param position 포지션
     */
    public record PlayerListingInfo(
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
     * @param name {@code team.name}
     * @param national {@code team.national} — 국가대표팀 여부
     */
    public record TeamInfo(long apiFootballTeamId, String name, boolean national) {
    }

    /**
     * 이적 기록 한 건 — {@code /transfers} 응답의 {@code transfers[]}에 대응한다.
     *
     * <p>시각 정보가 없고 날짜뿐이다.<br>
     * 이적 당일 경기는 새 팀({@code teamInId}) 소속으로 처리한다.</p>
     *
     * @param date 이적 날짜
     * @param teamOutId 떠난 팀 {@code teams.out.id} — 시즌 첫 구간의 소속팀을 여기서 얻는다
     * @param teamInId 합류한 팀 {@code teams.in.id}
     */
    public record TransferRecord(LocalDate date, long teamOutId, long teamInId) {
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
    public record TeamSeasonFixture(long externalFixtureId, LocalDate kickoffDate,
                             long leagueId, String statusShort) {
    }

    /**
     * 대회 하나의 시즌 달력 — {@code /leagues} 응답에서 해당 시즌 원소만 뽑은 결과.
     *
     * @param leagueId {@code league.id}
     * @param startDate {@code seasons[].start}
     * @param endDate {@code seasons[].end}
     */
    public record CompetitionCalendar(long leagueId, LocalDate startDate, LocalDate endDate) {
    }
}
