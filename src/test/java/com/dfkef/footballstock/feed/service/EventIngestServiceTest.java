package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import com.dfkef.footballstock.feed.provider.dto.NormalizedEvent;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/**
 * {@link EventIngestService} — 전 provider 공통 깔때기의 수신 규칙 스펙.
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
 */
class EventIngestServiceTest {

    /** 주입 Clock의 고정 시각 — receivedAt 단언의 기준 (ClockConfig 규칙). */
    private static final Instant NOW = Instant.parse("2026-07-23T20:00:00Z");

    private final PlayerMatchEventRepository eventRepository = mock(PlayerMatchEventRepository.class);
    private final FixtureRepository fixtureRepository = mock(FixtureRepository.class);
    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final FixtureRosterService fixtureRosterService = mock(FixtureRosterService.class);
    private final DividendService dividendService = mock(DividendService.class);
    private final com.dfkef.footballstock.economy.repository.DividendEntitlementRepository entitlementRepository =
            mock(com.dfkef.footballstock.economy.repository.DividendEntitlementRepository.class);
    private final com.dfkef.footballstock.user.service.NotificationService notificationService =
            mock(com.dfkef.footballstock.user.service.NotificationService.class);
    private final Clock clock = mock(Clock.class);

    private final EventIngestService service = new EventIngestService(
            eventRepository, fixtureRepository, playerRepository, fixtureRosterService,
            dividendService,
                entitlementRepository, notificationService, clock);

    @BeforeEach
    void returnSavedEventFromRepository() {
        when(clock.instant()).thenReturn(NOW);
        when(eventRepository.save(any(PlayerMatchEvent.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    /** 경기 이벤트 골격 — S6 시나리오의 67분 골. */
    private NormalizedEvent goalEvent(String externalEventId) {
        return new NormalizedEvent(
                "REPLAY", externalEventId, 10L, 7L, null,
                "Player 7", EventType.GOAL, 67, null);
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
            PlayerMatchEvent original = mock(PlayerMatchEvent.class);
            when(original.getVersion()).thenReturn(1);
            when(eventRepository.findByProviderAndExternalEventId("REPLAY", "ev-1"))
                    .thenReturn(Optional.of(original));
            Fixture fixture = mock(Fixture.class);
            when(fixtureRepository.findById(10L)).thenReturn(Optional.of(fixture));
            when(fixtureRepository.getReferenceById(10L)).thenReturn(fixture);
            NormalizedEvent varCancel = new NormalizedEvent(
                    "REPLAY", "ev-2", 10L, 7L, null, "Player 7",
                    EventType.VAR_CANCEL, 74, "ev-1");

            // when
            service.ingest(varCancel);

            // then — 과거를 지우면 그 과거를 참조한 기록(봇 주문·거래)이 설명 불가능해진다 (S6)
            verify(eventRepository, never()).delete(any());
            verify(eventRepository, never()).deleteById(any());
            // 정정은 새 이벤트 저장과 원본을 가리키는 다음 버전으로 표현한다.
            ArgumentCaptor<PlayerMatchEvent> captor = ArgumentCaptor.forClass(PlayerMatchEvent.class);
            verify(eventRepository).save(captor.capture());
            PlayerMatchEvent saved = captor.getValue();
            assertEquals(EventType.VAR_CANCEL, saved.getEventType());
            assertSame(original, saved.getSupersedesEvent());
            assertEquals(2, saved.getVersion());
        }

        @Test
        @DisplayName("뉴스 이벤트(D17)는 fixture·minute 없이 저장된다 — 심리 채널")
        void newsEventHasNoFixture() {
            // given — 부상 뉴스: 경기에 속하지 않는 이벤트 (D17 — 배당 계산에서 제외되는 채널)
            when(eventRepository.existsByProviderAndExternalEventId("MANUAL", "news-1"))
                    .thenReturn(false);
            NormalizedEvent injuryNews = new NormalizedEvent(
                    "MANUAL", "news-1", null, 7L, null, "Player 7",
                    EventType.INJURY, null, null);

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

        @Test
        @DisplayName("선수 번호가 없는 이벤트는 Player 조회 없이 저장한다")
        void eventWithoutExternalPlayerIdSkipsPlayerLookup() {
            Fixture fixture = mock(Fixture.class);
            when(fixtureRepository.findById(10L)).thenReturn(Optional.of(fixture));
            NormalizedEvent teamEvent = new NormalizedEvent(
                    "API_FOOTBALL", "ev-team", 10L, null, 50L, null,
                    EventType.VAR, 20, null);

            service.ingest(teamEvent);

            ArgumentCaptor<PlayerMatchEvent> captor = ArgumentCaptor.forClass(PlayerMatchEvent.class);
            verify(eventRepository).save(captor.capture());
            assertNull(captor.getValue().getExternalPlayerId());
            assertEquals(50L, captor.getValue().getExternalTeamId());
            verifyNoInteractions(playerRepository);
        }

        @Test
        @DisplayName("외부 선수·팀 번호와 해석된 상장 선수 참조를 저장한다")
        void savesExternalPlayerAndTeamIds() {
            Fixture fixture = mock(Fixture.class);
            Player player = mock(Player.class);
            when(fixtureRepository.findById(10L)).thenReturn(Optional.of(fixture));
            when(playerRepository.findByExternalPlayerId(276L)).thenReturn(Optional.of(player));
            NormalizedEvent event = new NormalizedEvent(
                    "API_FOOTBALL", "ev-ids", 10L, 276L, 50L,
                    "E. Haaland", EventType.GOAL, 12, null);

            service.ingest(event);

            ArgumentCaptor<PlayerMatchEvent> captor = ArgumentCaptor.forClass(PlayerMatchEvent.class);
            verify(eventRepository).save(captor.capture());
            PlayerMatchEvent saved = captor.getValue();
            assertEquals(276L, saved.getExternalPlayerId());
            assertEquals(50L, saved.getExternalTeamId());
            assertSame(player, saved.getPlayer());
        }

        @Test
        @DisplayName("API 경기의 수기 이벤트를 보충해도 경기 수집·정산 provider는 유지한다")
        void manualEventDoesNotReplaceOriginalFixtureProvider() {
            Fixture apiFixture = Fixture.builder()
                    .provider("API_FOOTBALL")
                    .externalFixtureId("1557406")
                    .competition("Premier League")
                    .homeTeam("Home")
                    .awayTeam("Away")
                    .kickoffAt(NOW.plusSeconds(3_600))
                    .status(FixtureStatus.LIVE)
                    .build();
            when(fixtureRepository.findById(10L)).thenReturn(Optional.of(apiFixture));
            NormalizedEvent manualEvent = new NormalizedEvent(
                    "MANUAL", "manual-1557406-goal", 10L, 276L, 50L,
                    "Player 7", EventType.GOAL, 64, null);

            service.ingest(manualEvent);

            assertEquals("API_FOOTBALL", apiFixture.getProvider());
            ArgumentCaptor<PlayerMatchEvent> captor = ArgumentCaptor.forClass(PlayerMatchEvent.class);
            verify(eventRepository).save(captor.capture());
            assertEquals("MANUAL", captor.getValue().getProvider());
            assertSame(apiFixture, captor.getValue().getFixture());
        }
    }

    @Nested
    @DisplayName("onFullTime — 경기 종료 신호")
    class OnFullTime {

        @Test
        void fullTimeGroupsTwoSavedPlayersIntoOneMemberNotice() {
            Fixture fixture = mock(Fixture.class);
            when(fixture.getStatus()).thenReturn(FixtureStatus.LIVE);
            when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(fixture));
            com.dfkef.footballstock.feed.domain.FixtureListedPlayer first =
                    mock(com.dfkef.footballstock.feed.domain.FixtureListedPlayer.class);
            com.dfkef.footballstock.feed.domain.FixtureListedPlayer second =
                    mock(com.dfkef.footballstock.feed.domain.FixtureListedPlayer.class);
            when(first.getPlayerId()).thenReturn(7L);
            when(second.getPlayerId()).thenReturn(8L);
            when(fixtureRosterService.findRoster(1L)).thenReturn(List.of(first, second));
            com.dfkef.footballstock.user.domain.Member member = mock(com.dfkef.footballstock.user.domain.Member.class);
            when(member.getId()).thenReturn(5L);
            Player firstPlayer = mock(Player.class);
            Player secondPlayer = mock(Player.class);
            when(entitlementRepository.findByFixtureIdAndPlayerId(1L, 7L)).thenReturn(List.of(
                    com.dfkef.footballstock.economy.domain.DividendEntitlement.builder()
                            .member(member).player(firstPlayer).quantityAtFt(2L).build()));
            when(entitlementRepository.findByFixtureIdAndPlayerId(1L, 8L)).thenReturn(List.of(
                    com.dfkef.footballstock.economy.domain.DividendEntitlement.builder()
                            .member(member).player(secondPlayer).quantityAtFt(3L).build()));
            service.onFullTime(1L);
            ArgumentCaptor<com.dfkef.footballstock.user.dto.NotificationCreateData> saved =
                    ArgumentCaptor.forClass(com.dfkef.footballstock.user.dto.NotificationCreateData.class);
            verify(notificationService).createNotification(saved.capture());
            assertEquals(2, saved.getValue().playerCount());
            assertEquals(5L, saved.getValue().memberId());
            assertEquals("1", saved.getValue().sourceKey());
        }

            @Test
        @DisplayName("정산 보류 중인 경기의 FT 재수신은 보류 상태를 유지한다")
        void fullTimeWhileSettlementHeldIsIgnored() {
            Fixture held = mock(Fixture.class);
            when(held.getStatus()).thenReturn(FixtureStatus.SETTLEMENT_HELD);
            when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(held));

            assertDoesNotThrow(() -> service.onFullTime(1L));

            verify(held, never()).finish(any());
            verifyNoInteractions(eventRepository);
        }

        @Test
        @DisplayName("LIVE 경기의 FT 수신은 경기를 종료 상태로 전환한다")
        void fullTimeOnLiveFixtureSucceeds() {
            // given — 진행 중이던 경기
            Fixture live = mock(Fixture.class);
            when(live.getStatus()).thenReturn(FixtureStatus.LIVE);
            when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(live));
            var firstRosterEntry = mock(com.dfkef.footballstock.feed.domain.FixtureListedPlayer.class);
            var secondRosterEntry = mock(com.dfkef.footballstock.feed.domain.FixtureListedPlayer.class);
            when(firstRosterEntry.getPlayerId()).thenReturn(7L);
            when(secondRosterEntry.getPlayerId()).thenReturn(8L);
            when(fixtureRosterService.findRoster(1L))
                    .thenReturn(List.of(firstRosterEntry, secondRosterEntry));

            // when
            assertDoesNotThrow(() -> service.onFullTime(1L));

            // then
            verify(live).finish(NOW);
            InOrder order = org.mockito.Mockito.inOrder(dividendService);
            order.verify(dividendService).onFullTime(1L, 7L);
            order.verify(dividendService).onFullTime(1L, 8L);
        }

        @Test
        @DisplayName("반복 FT는 최초 종료 시각과 최초 보유량 스냅샷을 유지한다")
        void repeatedFullTimePreservesFinishedAtAndEntitlementTrigger() {
            Fixture live = Fixture.builder()
                    .provider("API_FOOTBALL")
                    .externalFixtureId("1557406")
                    .competition("Premier League")
                    .homeTeam("Home")
                    .awayTeam("Away")
                    .kickoffAt(NOW.minusSeconds(7_200))
                    .status(FixtureStatus.LIVE)
                    .build();
            var rosterEntry = mock(com.dfkef.footballstock.feed.domain.FixtureListedPlayer.class);
            when(rosterEntry.getPlayerId()).thenReturn(7L);
            when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(live));
            when(fixtureRosterService.findRoster(1L)).thenReturn(List.of(rosterEntry));

            service.onFullTime(1L);
            when(clock.instant()).thenReturn(NOW.plusSeconds(60));
            service.onFullTime(1L);

            assertEquals(NOW, live.getFinishedAt());
            assertEquals(FixtureStatus.FINISHED, live.getStatus());
            verify(dividendService, times(1)).onFullTime(1L, 7L);
        }
    }
}
