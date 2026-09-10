package com.dfkef.footballstock.global.common;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** {@link MarketConfig}(§5)에 저장된 튜닝 파라미터(§3.5)를 타입 변환해 조회한다. */
@Service
@RequiredArgsConstructor
public class MarketConfigService {

    private static final String FEE_RATE_BP = "fee_rate_bp";
    private static final String DAILY_BONUS_THRESHOLD_PT = "daily_bonus_threshold_pt";

    private final MarketConfigRepository marketConfigRepository;

    /**
     * 현재 주문에 적용할 수수료율을 basis point로 조회한다.
     *
     * @return 현재 수수료율(bp). {@code 25 = 0.25%}
     */
    public int getFeeRateBp() {
        return Math.toIntExact(getLong(FEE_RATE_BP));
    }

    /**
     * 저자산 충전 보너스가 보장하는 총자산 기준선을 조회한다(D25).
     *
     * @return 보너스 기준 총자산(pt)
     */
    public long getDailyBonusThresholdPt() {
        return getLong(DAILY_BONUS_THRESHOLD_PT);
    }

    /**
     * 설정값을 정수로 조회한다.
     * <p>
     * 키가 없으면 예외를 던진다 — 시드 데이터가 §3.5의
     * 초기값을 미리 삽입해두므로 정상 경로에서는 항상 존재해야 한다.
     *
     * @param key 설정 키 (예: 수수료율, 발행량 등 §3.5의 파라미터)
     * @return 파싱된 정수 값
     */
    public long getLong(String key) {
        return Long.parseLong(getText(key));
    }

    /**
     * 설정값을 문자열 그대로 조회한다.
     *
     * @param key 설정 키
     * @return 저장된 설정 문자열
     */
    public String getText(String key) {
        MarketConfig config = marketConfigRepository.findById(key)
                .orElseThrow(() -> new IllegalStateException(
                        "market config not found. key=" + key));

        return config.getValue();
    }
}
