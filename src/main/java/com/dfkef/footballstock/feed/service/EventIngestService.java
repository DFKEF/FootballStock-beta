package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.provider.NormalizedEvent;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 전 provider 공통 깔때기 — 멱등·정정 처리 후 저장하고, FT면 배당 스냅샷을 트리거한다. */
@Service
@RequiredArgsConstructor
public class EventIngestService {

    private final PlayerMatchEventRepository eventRepository;
    private final FixtureRepository fixtureRepository;
    private final Clock clock;
    // TODO Week 3: DividendService 주입 (FT → onFullTime)

    /**
     * 정규화된 이벤트 하나를 수신·저장한다.
     * <p>
     * TODO Week 3:
     * <ol>
     *   <li>{@code UNIQUE(provider, external_event_id)} 중복이면 무시 (§5 멱등성)
     *   <li>{@code supersedesExternalEventId}를 내부 id로 해석해 체인을 연결한다
     *       (VAR 취소 등)
     *   <li>INSERT ({@code receivedAt}은 주입된 {@link Clock}으로)
     * </ol>
     * FT 판정은 이 메서드가 하지 않는다 — {@link NormalizedEvent}는 선수 이벤트라
     * "경기가 끝났다"를 표현할 수 없다. FT는 {@link #onFullTime}이 별도로 받는다.
     *
     * @param event provider가 정규화해 넘긴 이벤트
     */
    public void ingest(NormalizedEvent event) {
        throw new UnsupportedOperationException("TODO Week 3");
    }

    /**
     * 경기 종료(FT) 신호를 수신한다 — 배당 파이프라인의 방아쇠.
     * <p>
     * 선수 이벤트({@code ingest})와 경기 상태 전이는 다른 채널이다. provider별 호출원:
     * Replay는 픽스처 JSON의 마지막에서, Manual은 관리자 FT 엔드포인트에서,
     * API(스트레치)는 폴링 응답의 경기 상태에서 호출한다.
     * <p>
     * TODO Week 3:
     * <ol>
     *   <li>{@code fixture.status = FINISHED} (이미 FINISHED면 무시 — FT 신호도
     *       중복 수신될 수 있다)
     *   <li>대상 선수 열거 — 이 경기의 {@code player_match_event}에 등장한
     *       상장 선수들 (한 경기에 여러 명일 수 있다)
     *   <li>선수 <b>id 오름차순</b>으로 각 선수 락을 잡고
     *       {@code DividendService.onFullTime(fixtureId, playerId)}를 순차 호출
     *       (보유 스냅샷 생성, D23) — 순서 고정은 데드락 방지
     * </ol>
     * <p>
     * 기준 시각 규칙: 배당락(D23)의 기준은 실제 경기 종료 시각이 아니라
     * <b>이 메서드가 스냅샷을 커밋한 시각</b>이다. FT 신호가 늦게 도착하면 그 사이
     * 매수자도 배당 대상에 포함된다 — 수신 지연을 소급 차단할 방법은 없고(그 거래
     * 자체는 정당한 체결), 지연을 줄이는 것은 provider의 품질 문제로 다룬다.
     *
     * @param fixtureId 종료된 경기 ID
     */
    public void onFullTime(long fixtureId) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
