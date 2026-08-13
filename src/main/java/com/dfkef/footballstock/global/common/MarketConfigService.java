package com.dfkef.footballstock.global.common;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** {@link MarketConfig}(§5)에 저장된 튜닝 파라미터(§3.5)를 타입 변환해 조회한다. */
@Service
@RequiredArgsConstructor
public class MarketConfigService {

    private final MarketConfigRepository marketConfigRepository;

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
        MarketConfig config = marketConfigRepository.findById(key)
                .orElseThrow(() -> new IllegalStateException(
                        "market config not found. key=" + key));

        return Long.parseLong(config.getValue());
    }
}
