package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository.PlayerDividendHistory;
import com.dfkef.footballstock.player.dto.PlayerDividendResponse;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.Team;
import com.dfkef.footballstock.player.domain.Competition;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.api.PlayerController;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.dto.PlayerResponse;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.repository.TeamRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.PageRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link PlayerService} 선수 목록·상세 조회 스펙 테스트.
 * <p>
 * 검증 규칙 (§9.2 선수 카드): 주당 가격 옆에 <b>시가총액(€k 환산)</b>을 동급 노출한다.
 * {@code 1pt ≒ €1} 스케일이므로 시총(pt) ÷ 1,000 = 몸값(€k) — "시총 = 살아있는
 * 몸값"으로 읽힌다 (FORMULAS §1). 체결이 없는 종목은 최근 체결가 대신 상장가를
 * 기준으로 표시한다 (DOMAIN-MODEL-MAP §2 D — 상장 직후 화면 규칙).
 */
class PlayerServiceTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void returnsStoredLeagueListWithoutLoadingPlayerPrices(boolean empty) throws Exception {
        CompetitionRepository competitionRepository = mock(CompetitionRepository.class);
        when(competitionRepository.findCurrentLeagues()).thenReturn(empty ? List.of() : List.of(
                Competition.builder().apiFootballLeagueId(140L).name("La Liga").countryName("Spain").build(),
                Competition.builder().apiFootballLeagueId(39L).name("Premier League").countryName("England").build()));
        PlayerService playerService = new PlayerService(playerRepository, tradeRepository,
                null, null, null, null, competitionRepository, null, Clock.systemUTC());

        MockMvcBuilders.standaloneSetup(new PlayerController(playerService)).build()
                .perform(get("/api/players/leagues"))
                .andExpect(status().isOk())
                .andExpect(content().json(empty ? "[]" : "[{\"leagueId\":140,\"leagueName\":\"La Liga\"},{\"leagueId\":39,\"leagueName\":\"Premier League\"}]"));
        org.mockito.Mockito.verifyNoInteractions(playerRepository, tradeRepository);
    }

    @Test
    void unknownCurrentLeagueKeepsBothResponseFieldsNull() {
        Player player = mockPlayer(1L, "Player", 20_000L, 10_000L);
        when(playerRepository.findById(1L)).thenReturn(Optional.of(player));
        PlayerResponse response = service.getPlayer(1L);
        org.junit.jupiter.api.Assertions.assertNull(response.leagueId());
        org.junit.jupiter.api.Assertions.assertNull(response.leagueName());
    }

    @Test
    void returnsCurrentLeagueForListDetailAndAdmin() {
        Player player = mockPlayer(1L, "Player", 20_000L, 10_000L);
        when(player.getExternalTeamId()).thenReturn(50L);
        when(player.getBotIntensity()).thenReturn(BotIntensity.HIGH);
        when(playerRepository.findAll()).thenReturn(List.of(player));
        when(playerRepository.findById(1L)).thenReturn(Optional.of(player));
        when(playerRepository.findAll(Sort.by("id"))).thenReturn(List.of(player));
        Team club = Team.builder().apiFootballTeamId(50L).name("Manchester City").national(false).build();
        club.updateCurrentLeague(39L);
        TeamRepository teamRepository = mock(TeamRepository.class);
        when(teamRepository.findAllById(List.of(50L))).thenReturn(List.of(club));
        CompetitionRepository competitionRepository = mock(CompetitionRepository.class);
        when(competitionRepository.findAllById(List.of(39L))).thenReturn(List.of(
                Competition.builder()
                        .apiFootballLeagueId(39L).name("Premier League").countryName("England").build()));
        PlayerService playerService = new PlayerService(playerRepository, tradeRepository,
                null, null, null, teamRepository, competitionRepository, null, Clock.systemUTC());
        JsonMapper mapper = JsonMapper.builder().build();

        List<PlayerResponse> responses = List.of(playerService.getPlayers().getFirst(),
                playerService.getPlayer(1L), playerService.getAdminPlayerInfo().getFirst().player());

        for (PlayerResponse response : responses) {
            JsonNode json = mapper.readTree(mapper.writeValueAsString(response));
            assertEquals(39L, json.path("leagueId").asLong());
            assertEquals("Premier League", json.path("leagueName").asString());
        }
    }

    @Test
    void returnsMarketCapInKForListDetailAndAdmin() {
        Player player = mockPlayer(1L, "Player", 20_000L, 10_000L);
        when(player.getBotIntensity()).thenReturn(BotIntensity.HIGH);
        when(playerRepository.findAll()).thenReturn(List.of(player));
        when(playerRepository.findById(1L)).thenReturn(Optional.of(player));
        when(playerRepository.findAll(Sort.by("id"))).thenReturn(List.of(player));
        JsonMapper mapper = JsonMapper.builder().build();
        List<PlayerResponse> responses = List.of(
                service.getPlayers().getFirst(), service.getPlayer(1L),
                service.getAdminPlayerInfo().getFirst().player());

        for (PlayerResponse response : responses) {
            JsonNode json = mapper.readTree(mapper.writeValueAsString(response));
            assertEquals(200_000L, json.path("marketCapEurK").asLong());
            assertFalse(json.has("marketCapEurM"));
        }
    }

    @Test
    void marketCapInKRoundsDown() {
        Player player = mockPlayer(1L, "Player", 50L, 10_001L);
        when(playerRepository.findById(1L)).thenReturn(Optional.of(player));
        JsonMapper mapper = JsonMapper.builder().build();

        JsonNode json = mapper.readTree(mapper.writeValueAsString(service.getPlayer(1L)));

        assertEquals(500L, json.path("marketCapEurK").asLong());
    }

    @Test
    void dividendHistoryIncludesStoredMatchStatsAndKeepsMissingStatsNull() {
        DividendPayoutRepository payoutRepository = mock(DividendPayoutRepository.class);
        PlayerDividendHistory played = mock(PlayerDividendHistory.class);
        PlayerDividendHistory missing = mock(PlayerDividendHistory.class);
        when(playerRepository.existsById(1L)).thenReturn(true);
        when(played.getFixtureId()).thenReturn(2L);
        when(played.getFixtureStatus()).thenReturn(FixtureStatus.SETTLED.name());
        when(played.getStatScoreMilli()).thenReturn(8_000L);
        when(played.getPerShareAmountUnit()).thenReturn(20_000L);
        when(played.getMinutes()).thenReturn(90);
        when(played.getGoals()).thenReturn(2);
        when(played.getAssists()).thenReturn(1);
        when(played.getRedCards()).thenReturn(0);
        when(missing.getFixtureId()).thenReturn(3L);
        when(missing.getFixtureStatus()).thenReturn(FixtureStatus.SETTLED.name());
        when(missing.getStatScoreMilli()).thenReturn(0L);
        when(missing.getPerShareAmountUnit()).thenReturn(0L);
        when(missing.getMinutes()).thenReturn(null);
        when(missing.getGoals()).thenReturn(null);
        when(missing.getAssists()).thenReturn(null);
        when(missing.getRedCards()).thenReturn(null);
        when(payoutRepository.findPlayerDividendHistory(1L)).thenReturn(List.of(played, missing));
        PlayerService dividendService = new PlayerService(playerRepository, tradeRepository,
                null, payoutRepository, null, null, null, null, Clock.systemUTC());

        List<PlayerDividendResponse> results =
                dividendService.getPlayerDividends(1L, PlayerService.DividendRange.ALL,
                        Pageable.unpaged()).getContent();

        assertEquals(90, results.getFirst().minutes());
        assertEquals(2, results.getFirst().goals());
        assertEquals(1, results.getFirst().assists());
        assertEquals(0, results.getFirst().redCards());
        org.junit.jupiter.api.Assertions.assertNull(results.getLast().minutes());
        org.junit.jupiter.api.Assertions.assertNull(results.getLast().goals());
    }

    @ParameterizedTest
    @CsvSource({
            "FINISHED,false", "SETTLEMENT_HELD,true",
            "SETTLEMENT_CANCELED,true", "SETTLED,false"
    })
    void mapsDividendHistoryStateAndSettlementTimeWithoutReplacingMissingOrZeroStats(
            FixtureStatus fixtureStatus, boolean missingStats
    ) {
        // 저장소가 반환한 상태와 지급 시각을 서로 독립된 자료로 준비한다.
        Instant kickoffAt = Instant.parse("2026-10-10T12:00:00Z");
        Instant settledAt = fixtureStatus == FixtureStatus.SETTLED
                ? Instant.parse("2026-10-11T14:15:16.123Z") : null;
        PlayerDividendHistory history = mock(PlayerDividendHistory.class);
        when(history.getFixtureId()).thenReturn(10L);
        when(history.getCompetition()).thenReturn("Premier League");
        when(history.getHomeTeam()).thenReturn("City");
        when(history.getAwayTeam()).thenReturn("Arsenal");
        when(history.getKickoffAt()).thenReturn(kickoffAt);
        when(history.getFixtureStatus()).thenReturn(fixtureStatus.name());
        when(history.getSettledAt()).thenReturn(settledAt);
        when(history.getStatScoreMilli()).thenReturn(missingStats ? 0L : 1_000L);
        when(history.getPerShareAmountUnit()).thenReturn(missingStats ? 0L : 2_000L);
        when(history.getMinutes()).thenReturn(missingStats ? null : 90);
        when(history.getGoals()).thenReturn(missingStats ? null : 0);
        when(history.getAssists()).thenReturn(missingStats ? null : 0);
        when(history.getRedCards()).thenReturn(missingStats ? null : 0);
        when(history.getRatingMilli()).thenReturn(missingStats ? null : 0);
        DividendPayoutRepository payoutRepository = mock(DividendPayoutRepository.class);
        when(playerRepository.existsById(1L)).thenReturn(true);
        when(payoutRepository.findPlayerDividendHistory(1L)).thenReturn(List.of(history));
        PlayerService dividendService = new PlayerService(playerRepository, tradeRepository,
                null, payoutRepository, null, null, null, null, Clock.systemUTC());

        PlayerDividendResponse response = dividendService.getPlayerDividends(
                1L, PlayerService.DividendRange.ALL, Pageable.unpaged()).getContent().getFirst();

        // 실제 서비스 변환이 기존 값과 새 상태를 함께 보존하는지 확인한다.
        assertAll(
                () -> assertEquals(10L, response.fixtureId()),
                () -> assertEquals("Premier League", response.competition()),
                () -> assertEquals("City", response.homeTeam()),
                () -> assertEquals("Arsenal", response.awayTeam()),
                () -> assertEquals(kickoffAt, response.kickoffAt()),
                () -> assertEquals(missingStats ? 0L : 1_000L, response.statScoreMilli()),
                () -> assertEquals(missingStats ? 0L : 2_000L, response.perShareAmountUnit()),
                () -> assertEquals(fixtureStatus, response.fixtureStatus()),
                () -> assertEquals(settledAt, response.settledAt()),
                () -> assertEquals(missingStats ? null : 90, response.minutes()),
                () -> assertEquals(missingStats ? null : 0, response.goals()),
                () -> assertEquals(missingStats ? null : 0, response.assists()),
                () -> assertEquals(missingStats ? null : 0, response.redCards()),
                () -> assertEquals(missingStats ? null : 0, response.ratingMilli())
        );
    }

    @ParameterizedTest
    @EnumSource(value = FixtureStatus.class,
            names = {"FINISHED", "SETTLEMENT_HELD", "SETTLEMENT_CANCELED", "SETTLED"})
    void returnsDividendStateAndSettlementTimeThroughPlayerHttp(FixtureStatus fixtureStatus)
            throws Exception {
        // HTTP 직렬화만 검증한다. 상태 판정과 DB 조회는 위 서비스·별도 통합 테스트가 맡는다.
        PlayerService playerService = mock(PlayerService.class);
        Instant kickoffAt = Instant.parse("2026-10-10T12:00:00Z");
        Instant settledAt = fixtureStatus == FixtureStatus.SETTLED
                ? Instant.parse("2026-10-11T14:15:16.123Z") : null;
        PlayerDividendResponse zeroRating = new PlayerDividendResponse(
                10L, "Premier League", "City", "Arsenal", kickoffAt,
                1_000L, 2_000L, settledAt, 90, 0, 0, 0, 0, fixtureStatus);
        PlayerDividendResponse missingStats = new PlayerDividendResponse(
                9L, "Premier League", "City", "Chelsea", kickoffAt.minusSeconds(86_400),
                0L, 0L, settledAt, null, null, null, null, null, fixtureStatus);
        PageRequest pageable = PageRequest.of(0, 10);
        when(playerService.getPlayerDividends(1L, PlayerService.DividendRange.ALL, pageable))
                .thenReturn(new PageImpl<>(List.of(zeroRating, missingStats), pageable, 2));

        MockMvcBuilders.standaloneSetup(new PlayerController(playerService))
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()).build()
                .perform(get("/api/players/1/dividend").param("range", "ALL")
                        .param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].fixtureId").value(10))
                .andExpect(jsonPath("$.content[0].competition").value("Premier League"))
                .andExpect(jsonPath("$.content[0].homeTeam").value("City"))
                .andExpect(jsonPath("$.content[0].awayTeam").value("Arsenal"))
                .andExpect(jsonPath("$.content[0].kickoffAt").value(kickoffAt.toString()))
                .andExpect(jsonPath("$.content[0].statScoreMilli").value(1_000))
                .andExpect(jsonPath("$.content[0].perShareAmountUnit").value(2_000))
                .andExpect(jsonPath("$.content[0].minutes").value(90))
                .andExpect(jsonPath("$.content[0].goals").value(0))
                .andExpect(jsonPath("$.content[0].assists").value(0))
                .andExpect(jsonPath("$.content[0].redCards").value(0))
                .andExpect(jsonPath("$.content[0].ratingMilli").value(0))
                .andExpect(jsonPath("$.content[0].fixtureStatus").value(fixtureStatus.name()))
                .andExpect(jsonPath("$.content[0].settledAt").hasJsonPath())
                .andExpect(jsonPath("$.content[0].settledAt").value(
                        settledAt == null ? nullValue() : org.hamcrest.Matchers.is(settledAt.toString())))
                .andExpect(jsonPath("$.content[1].fixtureId").value(9))
                .andExpect(jsonPath("$.content[1].statScoreMilli").value(0))
                .andExpect(jsonPath("$.content[1].perShareAmountUnit").value(0))
                .andExpect(jsonPath("$.content[1].fixtureStatus").value(fixtureStatus.name()))
                .andExpect(jsonPath("$.content[1].settledAt").hasJsonPath())
                .andExpect(jsonPath("$.content[1].settledAt").value(
                        settledAt == null ? nullValue() : org.hamcrest.Matchers.is(settledAt.toString())))
                .andExpect(jsonPath("$.content[1].minutes").hasJsonPath())
                .andExpect(jsonPath("$.content[1].minutes").value(nullValue()))
                .andExpect(jsonPath("$.content[1].goals").hasJsonPath())
                .andExpect(jsonPath("$.content[1].goals").value(nullValue()))
                .andExpect(jsonPath("$.content[1].assists").hasJsonPath())
                .andExpect(jsonPath("$.content[1].assists").value(nullValue()))
                .andExpect(jsonPath("$.content[1].redCards").hasJsonPath())
                .andExpect(jsonPath("$.content[1].redCards").value(nullValue()))
                .andExpect(jsonPath("$.content[1].ratingMilli").hasJsonPath())
                .andExpect(jsonPath("$.content[1].ratingMilli").value(nullValue()));
        org.mockito.Mockito.verify(playerService).getPlayerDividends(
                1L, PlayerService.DividendRange.ALL, pageable);
    }

    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final TradeRepository tradeRepository = mock(TradeRepository.class);
    private final PlayerService service = new PlayerService(playerRepository, tradeRepository);

    /** Player는 보호 생성자만 있어(§3.3) getter를 스텁한 목으로 준비한다. */
    private Player mockPlayer(long id, String name, long listingPricePt, long totalShares) {
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(id);
        when(player.getName()).thenReturn(name);
        when(player.getTeam()).thenReturn("Manchester City");
        when(player.getPosition()).thenReturn("FW");
        when(player.getListingPrice()).thenReturn(listingPricePt);
        when(player.getTotalShares()).thenReturn(totalShares);
        when(player.getStatus()).thenReturn(PlayerStatus.LISTED);
        return player;
    }

    @Test
    void adminInfoIncludesExternalIdAndBotIntensity() {
        Player player = mockPlayer(1L, "Erling Haaland", 20_000L, 10_000L);
        when(player.getExternalPlayerId()).thenReturn(276L);
        when(player.getBotIntensity()).thenReturn(BotIntensity.LOW);
        when(playerRepository.findAll(Sort.by("id"))).thenReturn(List.of(player));

        var info = service.getAdminPlayerInfo();

        assertEquals(276L, info.getFirst().externalPlayerId());
        assertEquals("LOW", info.getFirst().botIntensity());
        assertEquals("LISTED", info.getFirst().player().status());
    }

    @ParameterizedTest
    @CsvSource({"20000,200000", "500,5000"})
    void listWithoutTradesUsesListingPrice(long price, long marketCap) {
        // given — 홀란드: 몸값 €200M → 상장가 20,000pt, 발행 10,000주. 아직 체결 0건
        Player haaland = mockPlayer(1L, "Erling Haaland", price, 10_000L);
        when(playerRepository.findAll()).thenReturn(List.of(haaland));

        // when
        List<PlayerResponse> responses = service.getPlayers();

        // then
        assertEquals(1, responses.size());
        PlayerResponse response = responses.get(0);
        assertEquals(1L, response.id());
        assertEquals("Erling Haaland", response.name());
        assertEquals(price, response.listingPricePt());
        // 체결 전 현재가는 상장가다 — 0이나 null로 두면 화면이 "가격 없음"이 된다
        assertEquals(price, response.lastPricePt());
        // 시총 = 20,000pt × 10,000주 = 200,000,000pt → ÷ 1,000 = 200,000€k (몸값 그대로)
        assertEquals(marketCap, response.marketCapEurK());
        assertEquals("LISTED", response.status());
        when(playerRepository.findById(1L)).thenReturn(Optional.of(haaland));
        assertEquals(response, service.getPlayer(1L));
    }

    @Test
    @DisplayName("최근 체결이 있으면 상장가 대신 체결가로 목록 시총을 계산한다")
    void listWithTradesUsesLatestTradePrice() {
        Player haaland = mockPlayer(1L, "Erling Haaland", 20_000L, 10_000L);
        Trade latestTrade = mock(Trade.class);
        when(latestTrade.getPlayerId()).thenReturn(1L);
        when(latestTrade.getPrice()).thenReturn(25_000L);
        when(playerRepository.findAll()).thenReturn(List.of(haaland));
        when(tradeRepository.findLatestByPlayerIdIn(List.of(1L)))
                .thenReturn(List.of(latestTrade));

        PlayerResponse response = service.getPlayers().get(0);

        assertEquals(25_000L, response.lastPricePt());
        assertEquals(250_000L, response.marketCapEurK());
    }

    @Test
    @DisplayName("선수 상세는 외부 번호와 거래 정지 사유·시각을 반환한다")
    void includesTradingStopDetails() {
        Player player = mockPlayer(1L, "Erling Haaland", 20_000L, 10_000L);
        Instant stoppedAt = Instant.parse("2026-10-06T00:00:00Z");
        when(player.getExternalPlayerId()).thenReturn(276L);
        when(player.getTradingStopReason()).thenReturn("경기 자료 수집 불가");
        when(player.getTradingStoppedAt()).thenReturn(stoppedAt);
        when(playerRepository.findById(1L)).thenReturn(Optional.of(player));

        PlayerResponse response = service.getPlayer(1L);

        assertEquals(276L, response.externalPlayerId());
        assertEquals("경기 자료 수집 불가", response.tradingStopReason());
        assertEquals(stoppedAt, response.tradingStoppedAt());
    }

    @Test
    @DisplayName("선수 응답에 현재 팀 카탈로그의 로고 URL을 포함한다")
    void includesCurrentTeamLogo() {
        Player player = mockPlayer(1L, "Erling Haaland", 20_000L, 10_000L);
        when(player.getExternalTeamId()).thenReturn(50L);
        Team team = mock(Team.class);
        when(team.getApiFootballTeamId()).thenReturn(50L);
        when(team.getLogoImgUrl()).thenReturn("https://example.com/city.png");
        TeamRepository teamRepository = mock(TeamRepository.class);
        when(playerRepository.findById(1L)).thenReturn(Optional.of(player));
        when(teamRepository.findAllById(List.of(50L))).thenReturn(List.of(team));
        PlayerService playerService = new PlayerService(
                playerRepository, tradeRepository, null, null, null,
                teamRepository, null, null, Clock.systemUTC());

        PlayerResponse response = playerService.getPlayer(1L);

        assertEquals("https://example.com/city.png", response.teamLogoUrl());
    }

    @Test
    @DisplayName("외부 팀 번호 확정 전에도 정확히 같은 팀 이름의 로고를 반환한다")
    void includesTeamLogoBeforeExternalTeamIdIsAssigned() {
        Player player = mockPlayer(1L, "Harry Kane", 9_000L, 10_000L);
        when(player.getTeam()).thenReturn("Bayern München");
        Team team = mock(Team.class);
        when(team.getName()).thenReturn("Bayern München");
        when(team.getLogoImgUrl()).thenReturn("https://media.api-sports.io/football/teams/157.png");
        TeamRepository teamRepository = mock(TeamRepository.class);
        when(playerRepository.findById(1L)).thenReturn(Optional.of(player));
        when(teamRepository.findAllByNameIn(List.of("Bayern München"))).thenReturn(List.of(team));
        PlayerService playerService = new PlayerService(
                playerRepository, tradeRepository, null, null, null,
                teamRepository, null, null, Clock.systemUTC());

        PlayerResponse response = playerService.getPlayer(1L);

        assertEquals("https://media.api-sports.io/football/teams/157.png", response.teamLogoUrl());
    }

    @ParameterizedTest
    @EnumSource(MatchSide.class)
    void getsNextFixture(MatchSide side) {
        Instant kickoffAt = Instant.parse("2026-09-24T12:00:00Z");
        FixtureRepository fixtureRepository = mock(FixtureRepository.class);
        FixtureRepository.NextFixtureRow fixture = mock(FixtureRepository.NextFixtureRow.class);
        Fixture fixtureInfo = mock(Fixture.class);
        when(playerRepository.existsById(1L)).thenReturn(true);
        when(fixture.getFixture()).thenReturn(fixtureInfo);
        when(fixture.getSide()).thenReturn(side);
        when(fixtureInfo.getCompetition()).thenReturn("Premier League");
        when(fixtureInfo.getAwayTeam()).thenReturn("Arsenal");
        when(fixtureInfo.getHomeTeam()).thenReturn("City");
        when(fixtureInfo.getKickoffAt()).thenReturn(kickoffAt);
        when(fixtureRepository.findNextFixtures(
                1L,
                FixtureStatus.SCHEDULED,
                Instant.parse("2026-09-23T00:00:00Z"),
                PageRequest.of(0, 1)))
                .thenReturn(List.of(fixture));
        PlayerService playerService = new PlayerService(
                playerRepository, tradeRepository, null, null, fixtureRepository,
                null, null, null,
                Clock.fixed(Instant.parse("2026-09-23T00:00:00Z"), ZoneOffset.UTC));

        PlayerResponse.NextFixture response = playerService.getNextFixture(1L);

        assertEquals("Premier League", response.competition());
        assertEquals(side.name(), response.side());
        assertEquals(side == MatchSide.HOME ? "Arsenal" : "City", response.opponentTeam());
        assertEquals(kickoffAt, response.kickoffAt());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void nextFixtureHandlesMissingPlayerAndEmptySchedule(boolean exists) {
        FixtureRepository fixtures = mock(FixtureRepository.class);
        when(playerRepository.existsById(1L)).thenReturn(exists);
        Instant now = Instant.parse("2026-09-23T00:00:00Z");
        if (exists) {
            when(fixtures.findNextFixtures(1L, FixtureStatus.SCHEDULED, now, PageRequest.of(0, 1)))
                    .thenReturn(List.of());
        }
        PlayerService playerService = new PlayerService(playerRepository, tradeRepository, null, null,
                fixtures, null, null, null, Clock.fixed(now, ZoneOffset.UTC));
        BusinessException failure = assertThrows(BusinessException.class, () -> playerService.getNextFixture(1L));
        assertEquals(exists ? ErrorCode.FIXTURE_NOT_FOUND : ErrorCode.PLAYER_NOT_FOUND, failure.getErrorCode());
        if (exists) {
            org.mockito.Mockito.verify(fixtures).findNextFixtures(1L, FixtureStatus.SCHEDULED, now, PageRequest.of(0, 1));
        } else {
            org.mockito.Mockito.verifyNoInteractions(fixtures);
        }
    }

    @Test
    @DisplayName("상세 조회: 없는 선수 ID는 PLAYER_NOT_FOUND")
    void getPlayerMissingThrows() {
        // given — 목의 기본 응답이 Optional.empty지만 의도를 드러내려 명시 스텁
        when(playerRepository.findById(99L)).thenReturn(Optional.empty());

        // when · then
        BusinessException ex = assertThrows(BusinessException.class, () -> service.getPlayer(99L));
        assertEquals(ErrorCode.PLAYER_NOT_FOUND, ex.getErrorCode());
    }

    @Test
    @DisplayName("빈 목록: 상장 종목이 없으면 빈 리스트 — null이나 예외가 아니다")
    void emptyCatalogueReturnsEmptyList() {
        // given
        when(playerRepository.findAll()).thenReturn(List.of());

        // when · then
        assertEquals(0, service.getPlayers().size());
    }
}
