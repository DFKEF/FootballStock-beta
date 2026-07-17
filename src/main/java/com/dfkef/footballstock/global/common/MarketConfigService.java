package com.dfkef.footballstock.global.common;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MarketConfigService {

    private final MarketConfigRepository marketConfigRepository;

    public long getLong(String key) {
        // TODO Week 1: 조회 후 파싱. 키 없으면 예외 (시드 데이터가 §3.5 초기값 삽입)
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
