package com.dfkef.footballstock.feed.dto;

import java.time.Instant;

/**
 * 관리자 리플레이 화면에서 사용하는 조회 응답.
 * <p>
 * 응답 record만 묶어 두는 이름표 클래스라 인스턴스를 만들지 않는다.
 * <b>쓰는 곳</b> — {@code AdminReplayController}({@code GET /api/admin/replay/files}, {@code GET /api/admin/replay/{fixtureId}/status}).
 */
public final class AdminReplayResponse {

    private AdminReplayResponse() {
    }

    /**
     * 업로드해 보관 중인 리플레이 경기 파일 한 건.
     * <p>
     * <b>만드는 곳</b> — {@code ReplayFixtureFileService.getFiles}(보관된 JSON에서 경기 정보만 꺼낸다).
     *
     * @param fileName 보관 파일 이름({@code {externalFixtureId}.json})
     * @param externalFixtureId 파일 속 경기 번호
     * @param competition 대회 이름
     * @param homeTeam 홈팀 이름
     * @param awayTeam 원정팀 이름
     * @param eventCount 파일에 든 이벤트 수
     * @param hasOdds 파일에 odds 객체가 있으면 참
     * @param uploadedAt 처음 업로드한 시각
     */
    public record File(
            String fileName,
            String externalFixtureId,
            String competition,
            String homeTeam,
            String awayTeam,
            int eventCount,
            boolean hasOdds,
            Instant uploadedAt
    ) {
    }

    /**
     * 경기 하나의 현재 리플레이 재생 상태.
     * <p>
     * <b>만드는 곳</b> — {@code ReplayProvider.getStatus}. 재생 중이 아니면 {@code running=false}에 나머지는 비거나 0이다.
     *
     * @param fixtureId 내부 경기 ID
     * @param running 재생 중이면 참
     * @param speed 배속. 재생 중이 아니면 {@code null}
     * @param startedAt 재생을 시작한 실제 시각. 재생 중이 아니면 {@code null}
     * @param elapsedMatchMinute 시작 뒤 흐른 실제 시간 × 배속을 경기 분으로 바꾼 값
     * @param processedEventCount 반영을 마친 이벤트 수
     * @param totalEventCount 재생 시작 때 파일에 있던 전체 이벤트 수
     */
    public record Status(
            long fixtureId,
            boolean running,
            Integer speed,
            Instant startedAt,
            long elapsedMatchMinute,
            int processedEventCount,
            int totalEventCount
    ) {
    }
}
