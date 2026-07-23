package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.dto.IntegrityReport;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 거래 기록 재생 검사기 — Week 2의 <b>첫</b> 구현 대상이다 (§6.4 착수 순서, 체결 엔진보다 먼저).
 * <p>
 * 안전망을 먼저 쳐두면 이후의 모든 정합성 버그가 "조용한 손상"이 아니라
 * "즉시 빨간 테스트"로 드러난다. 통합 테스트와 관리자 API
 * ({@code GET /api/admin/integrity}) 양쪽에서 사용한다 (§4.3).
 */
@Service
@RequiredArgsConstructor
public class TransactionReplayVerifier {

    private final AccountTransactionRepository accountTransactionRepository;
    // TODO Week 2: WalletRepository, HoldingRepository 주입

    /**
     * 거래 기록을 재생해 정합성을 검증한다.
     * <p>
     * 명세 (§4.3 검증 도구 + §6.3 불변식):
     * <ol>
     *   <li>거래 기록 전체를 계좌별로 재생(합산)해 기대 잔액·보유량을 산출한다
     *   <li>현재 상태와 대조한다 — 대조식은 반드시 <b>예약 포함 합계</b>다:
     *       {@code wallet.balance + lockedBalance} / {@code holding.quantity +
     *       lockedQuantity}. 예약은 소유권 이동이 아니라 잠금이므로 거래 기록에
     *       남지 않는다 — 가용 잔액만 대조하면 미체결 주문이 하나만 있어도 오탐이 난다
     *   <li>{@code 거래 그룹}별 {@code Σcash = 0}·{@code Σshare = 0}을 재검증한다
     *   <li>주식 총량이 {@code SHARE_ISSUER} 차변 합(= 발행량)과 같은지 확인한다 (§6.3-2)
     *   <li>음수 잔액·보유가 없는지 확인한다 (§6.3-3)
     * </ol>
     * 추가로 통화량 지표(유통량·누적 발행·누적 소각)도 함께 산출한다
     * (§3.4 — 회계 균형은 통화 보존과 다르다, D24).
     *
     * @return 정합성 판정과 통화량 지표를 담은 보고서
     */
    public IntegrityReport verify() {
        throw new UnsupportedOperationException("TODO Week 2 - 본인 구현, 체결 엔진보다 먼저");
    }
}
