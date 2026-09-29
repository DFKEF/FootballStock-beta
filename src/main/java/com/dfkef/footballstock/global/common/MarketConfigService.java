package com.dfkef.footballstock.global.common;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * {@link MarketConfig}에 문자열로 저장된 설정값을 꺼내 필요한 타입으로 바꿔 주는 서비스.
 * <p>
 * <b>호출하는 곳</b> — 주문 접수(수수료율), 상장(발행량·대회 factor), 경기 정산(유예 분), 라이브 폴링(주기),
 * 봇 엔진·봇 주문 TTL 청소기, 선수 조회(대회별 시즌 주기), 지갑 API(보너스 기준선).
 * <p>
 * 캐시가 없어 호출할 때마다 DB에서 읽는다. 값을 바꾸면 다음 호출부터 반영되지만,
 * {@code LiveEventPollingScheduler}의 주기처럼 서버 기동 때 한 번 읽어 두는 값은 재시작해야 바뀐다.
 */
@Service
@RequiredArgsConstructor
public class MarketConfigService {

    private static final String FEE_RATE_BP = "fee_rate_bp";
    private static final String DAILY_BONUS_THRESHOLD_PT = "daily_bonus_threshold_pt";

    private final MarketConfigRepository marketConfigRepository;

    /**
     * 현재 주문에 적용할 수수료율을 basis point로 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code MarketQueryService.getFeeRateBp}(수수료율 조회 API).
     * 주문 접수({@code OrderService})와 봇 수량 계산은 같은 키를 {@link #getLong}으로 직접 읽는다.
     *
     * @return 현재 수수료율(bp). {@code 25 = 0.25%}
     */
    public int getFeeRateBp() {
        return Math.toIntExact(getLong(FEE_RATE_BP));
    }

    /**
     * 저자산 충전 보너스가 보장하는 총자산 기준선을 조회한다(D25).
     * <p>
     * <b>호출하는 곳</b> — {@code WalletController}가 화면에 보너스 기준선을 보여 줄 때.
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
     * 값이 숫자가 아니면 {@code NumberFormatException}이 난다.
     * <p>
     * <b>호출하는 곳</b> — 대부분의 설정 소비자. {@code LiveEventPollingScheduler}는 {@code @Scheduled} 표현식 안에서도 이 메서드를 부른다.
     *
     * @param key 설정 키 (예: 수수료율, 발행량 등 §3.5의 파라미터)
     * @return 파싱된 정수 값
     */
    public long getLong(String key) {
        return Long.parseLong(getText(key));
    }

    /**
     * 설정값을 문자열 그대로 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #getLong}, 그리고 {@code PlayerService}가 대회 이름을 키로 시즌 주기 문자열을 읽어 분기할 때.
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
