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
 * 종목(선수) 마스터.
 * <p>
 * 이 행이 종목 직렬화의 락 대상이다 (D21/D39) — 체결·취소·배당 스냅샷 전부
 * 이 행을 {@code SELECT ... FOR UPDATE}로 잠근 뒤 진행한다.
 * {@link #es0BaselineMilli}·{@link #dividendUnit}은 상장 시 1회 고정되며
 * 이후 절대 갱신하지 않는다 (D3/D11).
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

    @Column(nullable = false)
    private String team;

    /** 표시용 메타데이터 — 현재 S 계산에는 사용하지 않는다 (D27/D33). */
    @Column(nullable = false, length = 20)
    private String position;

    @Column(name = "market_value_eur_m", nullable = false)
    private int marketValueEurM;

    /** 상장가(pt, 호가 단위) — {@code 몸값(€M) × 100} (§3.2). */
    @Column(nullable = false)
    private long listingPrice;

    @Column(nullable = false)
    private long totalShares;

    /** 기대 기준선 {@code E[S]₀ × 1,000} 고정 스케일 (부동소수점 금지, D22). 하한은 {@code 0.5}(=500) (D26). */
    @Column(nullable = false)
    private long es0BaselineMilli;

    /** 배당 단가 D(unit 정밀도, D22) — {@code 상장가 × 0.2% ÷ E[S]₀}. */
    @Column(nullable = false)
    private long dividendUnit;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BotIntensity botIntensity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PlayerStatus status;

    @Column(nullable = false)
    private Instant listedAt;

    /** 관리자 요청으로 이 종목의 봇 참여 강도를 바꾼다. */
    public void changeBotIntensity(BotIntensity botIntensity) {
        this.botIntensity = botIntensity;
    }

    /** 경기 일정 동기화에서 확인한 현재 소속팀과 표시용 프로필을 함께 갱신한다. */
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
                   int marketValueEurM, long listingPrice, long totalShares,
                   long es0BaselineMilli, long dividendUnit,
                   BotIntensity botIntensity, PlayerStatus status, Instant listedAt) {
        this.externalPlayerId = externalPlayerId;
        this.externalTeamId = externalTeamId;
        this.name = name;
        this.photoUrl = photoUrl;
        this.team = team;
        this.position = position;
        this.marketValueEurM = marketValueEurM;
        this.listingPrice = listingPrice;
        this.totalShares = totalShares;
        this.es0BaselineMilli = es0BaselineMilli;
        this.dividendUnit = dividendUnit;
        this.botIntensity = botIntensity;
        this.status = status;
        this.listedAt = listedAt;
    }
}
