package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 선수 상장(IPO)과 봇 강도 조절을 담당한다. */
@Service
@RequiredArgsConstructor
public class ListingService {

    private final PlayerRepository playerRepository;
    private final Es0Calculator es0Calculator;
    private final Clock clock;
    // TODO Week 1: LedgerService 주입 (IPO 원장 기록)

    /**
     * 선수를 상장한다 (IPO, §3.2).
     * <p>
     * TODO Week 1: 하나의 {@code @Transactional} 안에서:
     * <ol>
     *   <li>요청의 두 시즌 {@code ΣS*}·팀 경기 수를 {@link Es0Calculator}에 전달해
     *       {@code E[S]₀} 계산
     *   <li>상장가 = {@code 몸값(€M) × 100 pt}, 발행량 10,000주 (market_config)
     *   <li>D = {@code 상장가 × 0.2% ÷ E[S]₀} — unit 정밀도, 이후 절대 갱신 금지 (D3)
     *   <li>{@code Player} INSERT ({@code status=LISTED}, {@code botIntensity} 기본값)
     *   <li>주식 발행 원장: {@code SHARE_ISSUER → TREASURY} 전량
     *       ({@code reason=SHARE_ISSUE}, D24)
     *   <li>MM 봇 배정: 발행량 30% + 운영 현금
     *       ({@code reason=IPO_ALLOC}/{@code MM_FUNDING}, §3.5)
     * </ol>
     *
     * @param request 상장 요청(선수 정보·몸값·E[S]₀ 산정 입력)
     * @return 생성된 선수 ID
     */
    public long listPlayer(ListingRequest request) {
        throw new UnsupportedOperationException("TODO Week 1");
    }

    /**
     * 선수의 봇 강도를 변경한다 (D10).
     * <p>
     * TODO Week 1: 구현.
     *
     * @param playerId  대상 선수 ID
     * @param intensity {@code HIGH}/{@code LOW}/{@code OFF} 중 하나
     */
    public void changeBotIntensity(long playerId, String intensity) {
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
