package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.TradeRepository;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.dto.PlayerResponse;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link PlayerService} 선수 목록·상세 조회 스펙 테스트.
 * <p>
 * 검증 규칙 (§9.2 선수 카드): 주당 가격 옆에 <b>시가총액(€M 환산)</b>을 동급 노출한다.
 * {@code 1pt ≒ €1} 스케일이므로 시총(pt) ÷ 1,000,000 = 몸값(€M) — "시총 = 살아있는
 * 몸값"으로 읽힌다 (FORMULAS §1). 체결이 없는 종목은 최근 체결가 대신 상장가를
 * 기준으로 표시한다 (DOMAIN-MODEL-MAP §2 D — 상장 직후 화면 규칙).
 */
class PlayerServiceTest {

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
    @DisplayName("체결 없는 종목: 최근 체결가 자리는 상장가, 시총은 상장가 기준 €M 환산")
    void listWithoutTradesUsesListingPrice() {
        // given — 홀란드: 몸값 €200M → 상장가 20,000pt, 발행 10,000주. 아직 체결 0건
        Player haaland = mockPlayer(1L, "Erling Haaland", 20_000L, 10_000L);
        when(playerRepository.findAll()).thenReturn(List.of(haaland));

        // when
        List<PlayerResponse> responses = service.getPlayers();

        // then
        assertEquals(1, responses.size());
        PlayerResponse response = responses.get(0);
        assertEquals(1L, response.id());
        assertEquals("Erling Haaland", response.name());
        assertEquals(20_000L, response.listingPricePt());
        // 체결 전 현재가는 상장가다 — 0이나 null로 두면 화면이 "가격 없음"이 된다
        assertEquals(20_000L, response.lastPricePt());
        // 시총 = 20,000pt × 10,000주 = 200,000,000pt → ÷ 1,000,000 = 200€M (몸값 그대로)
        assertEquals(200L, response.marketCapEurM());
        assertEquals("LISTED", response.status());
    }

    @Test
    @DisplayName("저가 종목: €5M 선수도 같은 규칙 — 상장가 500pt, 시총 5€M (§3.2 예시)")
    void lowValuePlayerScalesTheSameWay() {
        // given — §3.2 워크드 예시: €5M 선수 → 500pt/주
        Player prospect = mockPlayer(2L, "Estevao", 500L, 10_000L);
        when(playerRepository.findAll()).thenReturn(List.of(prospect));

        // when
        List<PlayerResponse> responses = service.getPlayers();

        // then — 500pt × 10,000주 = 5,000,000pt → ÷ 1,000,000 = 5€M
        assertEquals(500L, responses.get(0).lastPricePt());
        assertEquals(5L, responses.get(0).marketCapEurM());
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
        assertEquals(250L, response.marketCapEurM());
    }

    @Test
    @DisplayName("상세 조회: 존재하는 선수는 목록과 같은 환산 규칙으로 응답한다")
    void getPlayerMapsSameRules() {
        // given
        Player haaland = mockPlayer(1L, "Erling Haaland", 20_000L, 10_000L);
        when(playerRepository.findById(1L)).thenReturn(Optional.of(haaland));

        // when
        PlayerResponse response = service.getPlayer(1L);

        // then — 목록과 상세가 다른 시총을 보여주면 안 된다
        assertEquals("Erling Haaland", response.name());
        assertEquals(20_000L, response.lastPricePt());
        assertEquals(200L, response.marketCapEurM());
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
