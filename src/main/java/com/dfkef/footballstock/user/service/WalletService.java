package com.dfkef.footballstock.user.service;

import com.dfkef.footballstock.user.dto.WalletResponse;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 지갑 조회와 저자산 충전 보너스를 담당한다. */
@Service
@RequiredArgsConstructor
public class WalletService {

    private final WalletRepository walletRepository;
    private final Clock clock;

    /**
     * 내 지갑 잔액을 조회한다.
     * <p>
     * TODO Week 1: 조회 후 unit을 pt로 변환해 응답한다 ({@link com.dfkef.footballstock.global.common.Money}).
     *
     * @param memberId 조회할 회원 ID
     * @return 잔액·예약액(pt)
     */
    public WalletResponse getWallet(long memberId) {
        throw new UnsupportedOperationException("TODO Week 1");
    }

    /**
     * 저자산 충전 보너스를 지급한다 (D15/D25).
     * <p>
     * 총자산이 {@code 20,000pt} 미만인 회원이 하루 한 번 요청 시 {@code 20,000pt}까지
     * 충전한다. <b>총자산 = (balance + lockedBalance) + Σ(quantity + lockedQuantity) ×
     * 시가</b> — 예약분을 반드시 포함한다. 가용 잔액만 세면 "전 재산을 매수 주문에
     * 예약해 가난해 보이게 만들고 → 보너스 수령 → 주문 취소로 복구"하는 악용이
     * 가능하다. 시가평가에는 최근 체결가가 필요해 market 조회에 의존하고,
     * 마지막 수령일 검사에는 주입된 {@link Clock}을 사용한다.
     * <p>
     * <b>{@code role=BOT} 회원은 자격 검사 이전에 거부한다 (D42).</b> 보너스의 목적은
     * 사람이 파산해 이탈하는 것을 막는 것인데 봇은 이탈하지 않는다. 봇에게 리필하면
     * 잘못된 전략의 봇도 자본이 줄지 않아, 유저가 늘어도 시장 지분이 봇에 고정된다.
     * 봇 손실은 실제로 자본을 줄여야 D18 리더보드가 밸런싱 계기판으로 쓸모가 있다.
     * <p>
     * TODO Week 1: ①role 검사(BOT이면 거부) → ②자격 검사 후 미충족 시
     * {@code BONUS_NOT_ELIGIBLE} 예외 → ③충족 시
     * {@code AccountTransactionService.record(reason=DAILY_BONUS)} 호출.
     *
     * @param memberId 보너스를 요청한 회원 ID
     */
    public void claimDailyBonus(long memberId) {
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
