package com.dfkef.footballstock.player.provider.dto;

import com.dfkef.footballstock.player.provider.ListingDataProvider;
import java.time.LocalDate;

/**
 * {@link ListingDataProvider}가 돌려주는 상장 보조 데이터 record 모음. 인스턴스는 만들지 않는다.
 * <p>
 * <b>만드는 곳</b> — {@code ApiFootballListingDataProvider}(API 응답 변환), {@code ManualPlayerDataProvider}(관리자 입력).
 * <b>쓰는 곳</b> — {@code ListingService}(분모 G 계산·국가대표 조각 제외), 수동 상장 요청과 경기 CSV 변환.
 */
public final class ListingData {
    private ListingData() {
    }

    /**
     * 관리자 상장 확인 화면에 표시할 외부 선수 정보.
     * <p>
     * <b>쓰는 곳</b> — {@code ListingService.getListingRequest}가 관리자 입력 몸값과 합쳐 {@code ListingRequest}로 만든다.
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
     * <p>
     * <b>쓰는 곳</b> — {@code ListingService.loadTeam}이 {@code Team} 카탈로그 행으로 저장한다.
     *
     * @param apiFootballTeamId {@code team.id}
     * @param name {@code team.name}
     * @param logoImgUrl {@code team.logo}
     * @param national {@code team.national} — 국가대표팀 여부
     */
    public record TeamInfo(
            long apiFootballTeamId,
            String name,
            String logoImgUrl,
            boolean national
    ) {
        /** 로고 URL 없이 만드는 보조 생성자. 로고는 {@code null}로 두고 팀 응답에서 로고가 빠진다. */
        public TeamInfo(long apiFootballTeamId, String name, boolean national) {
            this(apiFootballTeamId, name, null, national);
        }
    }

    /**
     * 이적 기록 한 건 — {@code /transfers} 응답의 {@code transfers[]}에 대응한다.
     *
     * <p>시각 정보가 없고 날짜뿐이다.<br>
     * 이적 당일 경기는 새 팀({@code teamInId}) 소속으로 처리한다.</p>
     * <p>
     * <b>쓰는 곳</b> — {@code ListingService.teamGames}가 시즌 안의 이적으로 소속 구간을 나눈다.
     *
     * @param date 이적 날짜
     * @param teamOutId 떠난 팀 {@code teams.out.id} — 시즌 첫 구간의 소속팀을 여기서 얻는다
     * @param teamInId 합류한 팀 {@code teams.in.id}
     */
    public record TransferRecord(LocalDate date, long teamOutId, long teamInId) {
    }

    /**
     * 팀·시즌 경기 한 건 — 소속 구간 필터와 개수 집계에 필요한 최소 필드만 담는다.
     * <p>
     * <b>쓰는 곳</b> — {@code ListingService.countFixtures}가 소속 구간·종료 상태·포함 대회로 걸러 센다.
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
     * <p>
     * <b>쓰는 곳</b> — {@code ListingService.teamGames}가 포함 대회들의 {@code min(시작)~max(종료)}로 시즌 범위를 정한다.
     *
     * @param leagueId {@code league.id}
     * @param startDate {@code seasons[].start}
     * @param endDate {@code seasons[].end}
     */
    public record CompetitionCalendar(long leagueId, LocalDate startDate, LocalDate endDate) {
    }
}
