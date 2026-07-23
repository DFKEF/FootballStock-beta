package com.dfkef.footballstock.feed.service;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import com.dfkef.footballstock.feed.provider.NormalizedEvent;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * {@link EventIngestService} — 전 provider 공통 깔때기의 수신 규칙 스펙 (TDD RED).
 * 골격이 {@code UnsupportedOperationException}을 던지는 동안은 전부 빨간불이 정상이다.
 * <p>
 * 검증 근거 문서:
 * <ul>
 *   <li>DOMAIN-MODEL-MAP §2 F — {@code UNIQUE(provider, external_event_id)} 멱등성,
 *       정정은 삭제가 아니라 supersede 체인, 뉴스 이벤트는 fixture·minute 없음</li>
 *   <li>SCENARIOS S6 — VAR 취소는 기존 이벤트를 지우지 않고 새 이벤트로 쌓는다</li>
 *   <li>PLAYER-EXCHANGE-DESIGN D17 — 경기 이벤트(배당 채널)와 뉴스 이벤트(심리 채널) 분리</li>
 *   <li>PLAYER-EXCHANGE-DESIGN D31 — {@code receivedAt}은 봇 반응 지연의 기준 시각,
 *       주입된 Clock으로 찍는다 (ClockConfig — {@code Instant.now()} 직접 호출 금지)</li>
 * </ul>
 * <p>
 * <b>추가할 케이스 — 현재 시그니처로는 컴파일이 안 돼 보류한 것들.</b>
 * 구현하면서 아래 시그니처가 생기면 이 파일에 테스트를 추가할 것:
 * <ul>
 *   <li>{@code DividendService} 생성자 주입 후 — FT 시
 *       {@code DividendService.onFullTime(fixtureId, playerId)} 위임 verify.
 *       한 경기에 상장 선수가 여럿이면 <b>선수 id 오름차순</b> 순차 호출 (데드락 방지,
 *       EventIngestService javadoc). 생성자가 바뀌면 이 파일의 서비스 생성부도 갱신</li>
 *   <li>{@code PlayerMatchEventRepository.findByProviderAndExternalEventId} 추가 후 —
 *       정정 이벤트의 {@code supersedesEvent}가 이전 이벤트를 가리키고
 *       {@code version}이 이전 +1 인지 단언 (정정 체인, DOMAIN-MODEL-MAP §2 F)</li>
 *   <li>{@code Fixture}에 상태 전이 수단(예: {@code finish()})이 생기면 —
 *       {@code onFullTime}이 LIVE → FINISHED로 바꾸는지 단언</li>
 *   <li>player 참조 해석 수단(PlayerRepository 주입 등)이 생기면 — 저장된 이벤트의
 *       {@code player}가 {@code NormalizedEvent.playerId}로 해석됐는지 단언</li>
 *   <li>{@code ErrorCode}에 경기 없음 상수가 생기면 — 모르는 fixtureId로
 *       {@code onFullTime} 호출 시 {@code BusinessException} 단언</li>
 * </ul>
 * 픽스처 제약: {@code PlayerMatchEvent}·{@code Fixture}는 공개 생성 수단(빌더·팩토리)이
 * 없어 테스트에서 직접 만들 수 없다 — 저장 결과는 ArgumentCaptor + getter로,
 * 조회 결과는 Mockito mock으로 대신한다.
 */
@Disabled("5단계: 정규화 이벤트 수집과 경기 종료 처리 구현 후 활성화")
class EventIngestServiceTest {

    /** 주입 Clock의 고정 시각 — receivedAt 단언의 기준 (ClockConfig 규칙). */
    private static final Instant NOW = Instant.parse("2026-07-23T20:00:00Z");

    private final PlayerMatchEventRepository eventRepository = mock(PlayerMatchEventRepository.class);
    private final FixtureRepository fixtureRepository = mock(FixtureRepository.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private final EventIngestService service =
            new EventIngestService(eventRepository, fixtureRepository, clock);

    /** 경기 이벤트 골격 — S6 시나리오의 67분 골. */
    private NormalizedEvent goalEvent(String externalEventId) {
        return new NormalizedEvent(
                "REPLAY", externalEventId, 10L, 7L, EventType.GOAL, 67, null, null);
    }

    @Nested
    @DisplayName("ingest — 정규화 이벤트 수신")
    class Ingest {

        @Test
        @DisplayName("신규 경기 이벤트는 저장되고, receivedAt은 주입 Clock 시각이다 (D31)")
        void savesNewMatchEvent() {
            // given — 처음 보는 (provider, externalEventId)
            when(eventRepository.existsByProviderAndExternalEventId("REPLAY", "ev-1"))
                    .thenReturn(false);
            // fixtureId 10 → fixture 참조 해석. findById/getReferenceById 어느 쪽을 쓰든 통과하도록 둘 다 스텁
            Fixture fixture = mock(Fixture.class);
            when(fixtureRepository.findById(10L)).thenReturn(Optional.of(fixture));
            when(fixtureRepository.getReferenceById(10L)).thenReturn(fixture);

            // when
            service.ingest(goalEvent("ev-1"));

            // then — 저장 1회, 필드가 NormalizedEvent 그대로 옮겨졌는지
            ArgumentCaptor<PlayerMatchEvent> captor = ArgumentCaptor.forClass(PlayerMatchEvent.class);
            verify(eventRepository).save(captor.capture());
            PlayerMatchEvent saved = captor.getValue();
            assertEquals("REPLAY", saved.getProvider());
            assertEquals("ev-1", saved.getExternalEventId());
            assertEquals(EventType.GOAL, saved.getEventType());
            assertEquals(67, saved.getMinute());
            assertSame(fixture, saved.getFixture());        // fixtureId가 참조로 해석됐다
            assertNull(saved.getSupersedesEvent());          // 최초 이벤트 — 정정 체인 시작점
            // receivedAt은 벽시계가 아니라 주입 Clock — 봇 반응 지연(D31) 판정의 기준 시각
            assertEquals(NOW, saved.getReceivedAt());
        }

        @Test
        @DisplayName("같은 (provider, externalEventId) 재수신은 조용히 무시한다 — 멱등 (§5)")
        void duplicateReceiveIsIdempotent() {
            // given — 폴링 특성상 같은 이벤트가 두 번 올 수 있다 (S6: "중복 수신은 걸러낸다")
            when(eventRepository.existsByProviderAndExternalEventId("REPLAY", "ev-1"))
                    .thenReturn(true);

            // when — 예외 없이 조용히 무시해야 한다 (두 번째 수신은 정상 상황이지 오류가 아님)
            assertDoesNotThrow(() -> service.ingest(goalEvent("ev-1")));

            // then — 두 번째는 저장하지 않는다
            verify(eventRepository, never()).save(any());
        }

        @Test
        @DisplayName("VAR 취소 정정은 삭제가 아니라 새 이벤트로 쌓인다 (S6)")
        void correctionAppendsInsteadOfDeleting() {
            // given — 74분 VAR 취소가 67분 골(ev-1)을 정정한다 (SCENARIOS S6)
            when(eventRepository.existsByProviderAndExternalEventId("REPLAY", "ev-2"))
                    .thenReturn(false);
            Fixture fixture = mock(Fixture.class);
            when(fixtureRepository.findById(10L)).thenReturn(Optional.of(fixture));
            when(fixtureRepository.getReferenceById(10L)).thenReturn(fixture);
            NormalizedEvent varCancel = new NormalizedEvent(
                    "REPLAY", "ev-2", 10L, 7L, EventType.VAR_CANCEL, 74, "ev-1", null);

            // when
            service.ingest(varCancel);

            // then — 과거를 지우면 그 과거를 참조한 기록(봇 주문·거래)이 설명 불가능해진다 (S6)
            verify(eventRepository, never()).delete(any());
            verify(eventRepository, never()).deleteById(any());
            // 정정은 새 이벤트 저장으로 표현한다. supersedesEvent 연결·version 증가 단언은
            // findByProviderAndExternalEventId가 생기면 추가 (클래스 javadoc 참조)
            ArgumentCaptor<PlayerMatchEvent> captor = ArgumentCaptor.forClass(PlayerMatchEvent.class);
            verify(eventRepository).save(captor.capture());
            assertEquals(EventType.VAR_CANCEL, captor.getValue().getEventType());
        }

        @Test
        @DisplayName("뉴스 이벤트(D17)는 fixture·minute 없이 저장된다 — 심리 채널")
        void newsEventHasNoFixture() {
            // given — 부상 뉴스: 경기에 속하지 않는 이벤트 (D17 — 배당 계산에서 제외되는 채널)
            when(eventRepository.existsByProviderAndExternalEventId("MANUAL", "news-1"))
                    .thenReturn(false);
            NormalizedEvent injuryNews = new NormalizedEvent(
                    "MANUAL", "news-1", null, 7L, EventType.INJURY, null, null, null);

            // when
            service.ingest(injuryNews);

            // then — fixture 없는 이벤트도 저장은 된다. DOMAIN-MODEL-MAP §2 F:
            // "fixture — 뉴스 이벤트는 null", "minute — 뉴스 이벤트는 null"
            ArgumentCaptor<PlayerMatchEvent> captor = ArgumentCaptor.forClass(PlayerMatchEvent.class);
            verify(eventRepository).save(captor.capture());
            PlayerMatchEvent saved = captor.getValue();
            assertEquals(EventType.INJURY, saved.getEventType());
            assertNull(saved.getFixture());
            assertNull(saved.getMinute());
            // fixtureId가 null이므로 경기 조회 자체가 없어야 한다 — 채널 분리의 증거
            verifyNoInteractions(fixtureRepository);
        }
    }

    @Nested
    @DisplayName("onFullTime — 경기 종료 신호")
    class OnFullTime {

        @Test
        @DisplayName("이미 FINISHED인 경기의 FT 재수신은 무시한다 — FT 신호도 중복될 수 있다")
        void repeatedFullTimeIsIgnored() {
            // given — onFullTime javadoc: "이미 FINISHED면 무시"
            Fixture finished = mock(Fixture.class);
            when(finished.getStatus()).thenReturn(FixtureStatus.FINISHED);
            when(fixtureRepository.findById(1L)).thenReturn(Optional.of(finished));

            // when — 예외 없이 무시
            assertDoesNotThrow(() -> service.onFullTime(1L));

            // then — 대상 선수 열거(이벤트 조회)로 내려가지 않는다.
            // 내려가면 보유 스냅샷(D23)이 두 번 뜰 수 있다 — 상태 확인이 1번 단계인 이유
            verifyNoInteractions(eventRepository);
        }

        @Test
        @Disabled("Fixture LIVE→FINISHED 전이를 관찰할 수 있는 API를 추가한 뒤 활성화")
        @DisplayName("LIVE 경기의 FT 수신은 정상 처리된다 (전이·위임 단언은 시그니처 추가 후)")
        void fullTimeOnLiveFixtureSucceeds() {
            // given — 진행 중이던 경기
            Fixture live = mock(Fixture.class);
            when(live.getStatus()).thenReturn(FixtureStatus.LIVE);
            when(fixtureRepository.findById(1L)).thenReturn(Optional.of(live));

            // when·then — 우선은 "거부하지 않는다"까지만.
            // LIVE → FINISHED 전이 단언은 Fixture에 전이 수단이 생기면,
            // DividendService.onFullTime(fixtureId, playerId) 위임 verify는 주입이 생기면
            // 추가한다 (클래스 javadoc의 추가할 케이스)
            assertDoesNotThrow(() -> service.onFullTime(1L));
        }
    }
}
