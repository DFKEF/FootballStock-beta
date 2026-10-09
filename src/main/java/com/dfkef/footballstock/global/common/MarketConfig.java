package com.dfkef.footballstock.global.common;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * {@code market_config} 테이블의 한 행 — 운영 중에 바꿀 수 있는 설정값 하나(키·값 문자열).
 * <p>
 * <b>왜 있나</b> — 수수료율·발행량·폴링 주기·정산 유예 같은 튜닝 값을 코드 상수로 두면 바꿀 때마다 재배포해야 한다
 * (D14 "관측하고 튜닝한다"). 값은 전부 문자열로 저장하고 {@link MarketConfigService}가 읽을 때 타입을 바꾼다.
 * <p>
 * <b>코드가 읽는 값의 예</b> — {@code fee_rate_bp}(수수료율), {@code total_shares_value}(발행량),
 * {@code daily_bonus_threshold_pt}(보너스 기준선), 정산 유예 분, 라이브 폴링 주기, 봇 LOW 강도·주문 TTL,
 * 대회 유형별 factor.
 * <p>
 * 이미 접수된 주문은 접수 때의 수수료율을 {@code Order.feeRateSnapshotBp}에 복사해 두므로 값을 바꿔도 기존 주문은 영향을 받지 않는다(D22).
 * {@code key}·{@code value}가 SQL 예약어와 겹쳐 컬럼 이름은 {@code config_key}·{@code config_value}다.
 */
@Entity
@Table(name = "market_config")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MarketConfig {

    @Id
    @Column(name = "config_key")
    private String key;

    @Column(name = "config_value", nullable = false)
    private String value;

    /** 기존 설정 행의 검증된 값을 변경한다. 호출: {@code MarketConfigService.updateSetting}(검증을 마친 뒤). */
    public void updateValue(String value) {
        this.value = value;
    }
}
