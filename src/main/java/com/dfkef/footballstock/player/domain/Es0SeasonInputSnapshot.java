package com.dfkef.footballstock.player.domain;

import com.dfkef.footballstock.player.dto.SeasonAdjustedScoreSummary;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 상장 시점에 {@code Es0Calculator}로 넘긴 시즌별 입력의 영수증 (D46) — <b>저장 후 불변</b>.
 * <p>
 * {@code E[S]₀}와 {@code D}는 상장 순간 동결되고 이후 절대 갱신하지 않는다(D3/D11).
 * 그러면 "무엇으로 그렇게 계산했는지"가 계약의 일부가 되는데, 최종값만 저장하면
 * 몇 년 뒤 "이 선수 분모가 42였나 76이었나"에 DB가 답을 못 한다. 무료 티어의 시즌
 * 창이 닫히면 API 재호출로도 복원할 수 없다.
 * <p>
 * <b>보장 범위:</b> 당시 계산기에 전달한 최종 입력과 데이터 출처를 보존한다.
 * 원시 API 응답 전체를 재현하는 표가 아니다 — 선수 조각별 스탯이나 대회별 {@code c}까지
 * 되돌리려면 원본 응답이 따로 있어야 한다.
 * <p>
 * 아무 계산도 이 표를 읽지 않는다. 상장 트랜잭션에서 시즌당 한 행 INSERT하고,
 * 사람이 근거를 물을 때만 조회한다. 그래서 선수당 두 행으로 끝난다.
 * <p>
 * 이름이 {@code ...Snapshot}인 이유: 계산 과정에서 쓰는 값 객체
 * {@code SeasonAdjustedScoreSummary}와 어순만 다른 이름이 되면
 * import 단계에서 헷갈린다. 계산용 값과 영속 스냅샷을 이름으로 갈라둔다.
 * <p>
 * <b>만드는 곳</b> — {@code ListingService.listPlayer} 끝에서 시즌 두 개를 {@code saveAll}한다.
 */
@Entity
@Table(name = "es0_season_input")
@IdClass(Es0SeasonInputId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Es0SeasonInputSnapshot {

    /** 상장한 선수의 내부 ID. **복합 PK 1/2** */
    @Id
    @Column(name = "player_id")
    private Long playerId;

    /** 시즌 시작 연도 ({@code 2024} = 2024/25). **복합 PK 2/2** */
    @Id
    @Column(name = "season_year")
    private Integer seasonYear;

    /** 그 시즌의 분자 — 대회별 환산점수 합계 {@code ΣS* × 1,000}. */
    @Column(nullable = false)
    private long adjustedScoreSumMilli;

    /**
     * 그 시즌의 분모 — 소속 기간 중 팀이 치른 포함 대회 공식 경기 수.
     * <p>
     * 팀의 시즌 전체 경기 수가 아니다. 시즌 중 이적하면 소속 구간별로 세어 합산한다
     * (퍼거슨 2024/25: Brighton 28 + West Ham 15 = 43).
     */
    @Column(nullable = false)
    private int teamGames;

    /**
     * 같은 포함 대회 범위의 선수 출전 수 — 상장 당시 p₀ 입력의 근거.
     * 이 컬럼이 생기기 전에 상장한 종목은 {@code null}이다.
     */
    private Integer appearances;

    /** 선수 스탯을 가져온 provider 키 (예: {@code "API_FOOTBALL"}). */
    @Column(nullable = false, length = 30)
    private String statsProvider;

    /** 리그 강도 소스 (예: {@code "OPTA"}) — 스탯 provider 키와 다른 값이다. */
    @Column(nullable = false, length = 30)
    private String strengthSource;

    /**
     * 사용한 리그 강도 묶음의 기준일.
     * <p>
     * 이 값이 없으면 어느 vintage를 썼는지 상장 시각으로 역추론해야 하는데,
     * 같은 vintage에 승인분이 나중에 추가되는 경우까지 따져야 해서 논증이 길어진다.
     * 컬럼 하나가 그 추론을 대체한다.
     */
    @Column(nullable = false)
    private LocalDate strengthSourceAsOfDate;

    @Builder
    private Es0SeasonInputSnapshot(Long playerId, Integer seasonYear, long adjustedScoreSumMilli,
                                   int teamGames, Integer appearances, String statsProvider, String strengthSource,
                                   LocalDate strengthSourceAsOfDate) {
        this.playerId = playerId;
        this.seasonYear = seasonYear;
        this.adjustedScoreSumMilli = adjustedScoreSumMilli;
        this.teamGames = teamGames;
        this.appearances = appearances;
        this.statsProvider = statsProvider;
        this.strengthSource = strengthSource;
        this.strengthSourceAsOfDate = strengthSourceAsOfDate;
    }
}
