package com.dfkef.footballstock.player.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 상장 종목(선수) 한 행 — 이 서비스에서 사고파는 대상이다(테이블 {@code player}).
 * <p>
 * <b>락 대상</b> — 체결·취소·배당 FT 스냅샷·봇 강도 변경이 전부 이 행을 {@code SELECT ... FOR UPDATE}로 잠근 뒤 진행한다(D21/D39).
 * 거래 흐름과 배당 흐름이 만나는 곳이 이 행이라, 같은 종목의 돈·주식 변경을 한 줄로 세운다.
 * <p>
 * <b>동결 값</b> — {@link #es0BaselineMilli}·{@link #dividendUnit}은 상장 때 한 번 정하고 절대 갱신하지 않는다(D3/D11).
 * 바뀌면 같은 활약에도 배당이 달라져 수익을 예측할 수 없다.
 * <p>
 * <b>만드는 곳</b> — {@code ListingService.listPlayer}. <b>바꾸는 곳</b> — 봇 강도({@code ListingService.changeBotIntensity}),
 * 거래 상태({@code ListingService.changeTradingStatus}),
 * 현재 소속·표시 프로필({@code APIbasedSyncService}의 일정 동기화).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Player {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * provider 쪽 선수 번호 (API-Football이면 {@code player.id}).
     * <p>
     * 이름으로 맞추면 이적·표기 차이에서 깨진다 — 통합 fixture 응답도 {@code events}
     * 블록은 축약형({@code "E. Haaland"}), {@code players} 블록은 풀네임을 준다.
     * {@code PlayerSeasonStatsProvider.fetchSeasonStats}가 이 값을 받으므로 그 시그니처에
     * 맞춰 숫자로 둔다 ({@code Fixture.externalFixtureId}가 문자열인 것과 다름 — 경기는
     * 수기·리플레이가 임의 문자열을 붙이지만 선수 번호는 API 정본만 쓴다).
     * <p>
     * 수기로 만든 테스트 선수는 없을 수 있어 null을 허용한다.
     */
    @Column(unique = true)
    private Long externalPlayerId;

    /** API-Football 현재 소속 클럽의 {@code team.id}. 확인 전에는 null이다. */
    @Column
    private Long externalTeamId;

    @Column(nullable = false)
    private String name;

    /** API-Football {@code player.photo} — 선수 목록·상세 표시용. */
    @Column(length = 255)
    private String photoUrl;

    /** 현재 소속팀 이름(표시용). 소속·경기 연결 판정에는 {@link #externalTeamId}를 쓴다. */
    @Column(nullable = false)
    private String team;

    /** 표시용 메타데이터 — 현재 S 계산에는 사용하지 않는다 (D27/D33). */
    @Column(nullable = false, length = 20)
    private String position;

    /** 상장 때 관리자가 입력한 몸값(€k). 상장가를 정하는 데만 쓰고 이후 기준으로 삼지 않는다(D4). */
    @Column(name = "market_value_eur_k", nullable = false)
    private int marketValueEurK;

    /** 상장가(pt, 호가 단위) — {@code floor(몸값(€k) ÷ 10)} (§3.2). */
    @Column(nullable = false)
    private long listingPrice;

    /** 총 발행 주식 수. 상장 때 {@code market_config.total_shares_value}에서 읽는다(MVP 10,000주). */
    @Column(nullable = false)
    private long totalShares;

    /** 기대 기준선 {@code E[S]₀ × 1,000} 고정 스케일 (부동소수점 금지, D22). 하한은 {@code 0.5}(=500) (D26). */
    @Column(nullable = false)
    private long es0BaselineMilli;

    /** 배당 단가 D(unit 정밀도, D22) — {@code 상장가 × 0.2% ÷ E[S]₀}. */
    @Column(nullable = false)
    private long dividendUnit;

    /** 상장 시 고정한 출전 비율 p₀(ppm). 계산할 수 없으면 null이다. */
    @Column(name = "participation_baseline_ppm")
    private Long participationBaselinePpm;

    /** 이 종목 봇 전원의 활동 강도. 상장 때 {@code HIGH}. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BotIntensity botIntensity;

    /** 거래 가능 상태. {@code LISTED}가 아니면 새 주문이 거절된다. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PlayerStatus status;

    /** 관리자 거래 정지 사유. 거래 재개 시 비운다. */
    @Column(length = 255)
    private String tradingStopReason;

    /** 현재 거래 정지가 시작된 시각. 사유 보완 시 최초 시각을 유지한다. */
    private Instant tradingStoppedAt;

    /** 상장 시각(주입된 Clock 기준). */
    @Column(nullable = false)
    private Instant listedAt;

    /**
     * 관리자 요청으로 이 종목의 봇 참여 강도를 바꾼다.
     * <p>
     * <b>호출하는 곳</b> — {@code ListingService.changeBotIntensity}(선수 행 락을 잡은 뒤, 필요하면 봇 주문 일괄 취소와 함께).
     */
    public void changeBotIntensity(BotIntensity botIntensity) {
        this.botIntensity = botIntensity;
    }

    /** 관리자가 선수의 신규 주문 가능 상태를 변경한다. */
    public void changeTradingStatus(PlayerStatus status) {
        this.status = status;
    }

    /**
     * 거래 정지의 최초 시각과 사유를 함께 기록하고 재개 시 정지 정보를 지운다.
     * <p>{@code ListingService.changeTradingStatus}가 선수 락 아래 호출한다.
     *
     * @param status 변경할 거래 상태
     * @param reason 정지 사유. 반복 정지 요청에서 생략하면 기존 사유 유지
     * @param now 주입된 Clock의 현재 시각
     */
    public void changeTradingStatus(PlayerStatus status, String reason, Instant now) {
        // 정지: 처음 정지한 시각은 유지하고, 사유는 새로 줄 때만 바꾼다. 그 밖의 상태: 정지 정보를 지운다.
        if (status == PlayerStatus.SUSPENDED) {
            if (tradingStoppedAt == null) {
                tradingStoppedAt = now;
            }
            if (reason != null) {
                tradingStopReason = reason;
            }
        } else {
            tradingStopReason = null;
            tradingStoppedAt = null;
        }

        this.status = status;
    }

    /** 상장 트랜잭션에서 p₀를 한 번 저장한다. */
    public void setParticipationBaselinePpm(Long participationBaselinePpm) {
        this.participationBaselinePpm = participationBaselinePpm;
    }

    /**
     * 경기 일정 동기화에서 확인한 현재 소속팀과 표시용 프로필을 함께 갱신한다.
     * <p>
     * 포지션·사진은 비어 있으면 기존 값을 지킨다. 동결 값({@code es0BaselineMilli}·{@code dividendUnit})은 건드리지 않는다.
     * <b>호출하는 곳</b> — {@code APIbasedSyncService}(현재 지원 정규리그와 확인된 구단 관계로 소속을 확정했을 때).
     */
    public void updateCurrentProfile(long externalTeamId, String team, String position, String photoUrl) {
        this.externalTeamId = externalTeamId;
        this.team = team;
        if (position != null && !position.isBlank()) {
            this.position = position;
        }
        if (photoUrl != null && !photoUrl.isBlank()) {
            this.photoUrl = photoUrl;
        }
    }

    @Builder
    private Player(Long externalPlayerId, Long externalTeamId, String name, String photoUrl,
                   String team, String position,
                   int marketValueEurK, long listingPrice, long totalShares,
                   long es0BaselineMilli, long dividendUnit,
                   BotIntensity botIntensity, PlayerStatus status, Instant listedAt) {
        this.externalPlayerId = externalPlayerId;
        this.externalTeamId = externalTeamId;
        this.name = name;
        this.photoUrl = photoUrl;
        this.team = team;
        this.position = position;
        this.marketValueEurK = marketValueEurK;
        this.listingPrice = listingPrice;
        this.totalShares = totalShares;
        this.es0BaselineMilli = es0BaselineMilli;
        this.dividendUnit = dividendUnit;
        this.botIntensity = botIntensity;
        this.status = status;
        this.listedAt = listedAt;
    }
}
