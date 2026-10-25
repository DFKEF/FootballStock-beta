package com.dfkef.footballstock.player.api;

import com.dfkef.footballstock.player.dto.PlayerDividendResponse;
import com.dfkef.footballstock.player.dto.PlayerResponse;
import com.dfkef.footballstock.player.service.PlayerService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 상장 선수 목록·상세 정보와 경기별 배당 이력을 조회하는 API({@code /api/players}).
 * <p>
 * 로그인 없이 부를 수 있다({@code SecurityConfig}의 {@code /api/players/**} 공개 규칙). 계산은 {@code PlayerService}가 한다.
 */
@RestController
@RequestMapping("/api/players")
@RequiredArgsConstructor
@Tag(name = "선수", description = "상장 선수 목록·상세와 경기별 배당 이력 조회")
public class PlayerController {

    private final PlayerService playerService;

    /** 상장 선수들의 현재 소속 정규리그를 중복 없이 조회한다. 미확인 리그는 제외한다. */
    @GetMapping("/leagues")
    @Operation(summary = "상장 선수 소속 리그 조회", description = "거래정지 선수를 포함한 현재 소속 리그의 번호·이름을 중복 없이 이름순으로 반환합니다.")
    public List<PlayerResponse.League> getLeagues() {
        return playerService.getLeagues();
    }

        /**
     * 상장 선수 목록을 포지션·대회·팀으로 필터링하고 화면 지표로 정렬해 조회한다.
     * <p>
     * 정렬 속성은 {@code id}, {@code marketCap}, {@code changeRate}, {@code price}를
     * 지원하며 방향은 Spring의 {@code sort=속성,asc|desc} 형식을 사용한다.
     *
     * @param query 선수 이름 검색어. 생략하면 전체
     * @param position 포지션. 생략하면 전체
     * @param competition 대회 이름. 생략하면 전체
     * @param team 현재 소속팀. 생략하면 전체
     * @param pageable 페이지 번호·크기·정렬 조건
     * @return 필터와 정렬이 적용된 상장 선수 페이지
     */
    @GetMapping
    @Operation(summary = "상장 선수 목록 조회", description = "선수 이름 검색, 포지션·대회·팀 필터와 가격·등락률·시가총액 정렬 및 페이지 조회를 지원합니다.")
    public Page<PlayerResponse> getPlayers(
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(required = false) String position,
            @RequestParam(required = false) String competition,
            @RequestParam(required = false) String team,
            @PageableDefault(size = 10, sort = "id") Pageable pageable
    ) {
        // 목록 화면이 선택한 필터·정렬·페이지 조건을 한 번에 적용한다.
        return playerService.getPlayers(query, position, competition, team, pageable);
    }

    /**
     * 선수의 기본 프로필과 현재가·전일 종가·주당 배당 정보를 조회한다.
     *
     * @param id 조회할 선수 ID
     * @return 선수 상세
     */
    @GetMapping("/{id}")
    @Operation(summary = "선수 상세 조회", description = "선수 프로필과 현재가·전일 종가·주당 배당·기대 배당을 반환합니다.")
    public PlayerResponse getPlayer(@PathVariable long id) {
        // 선수 상세 화면에 필요한 고정 정보와 시장 지표를 함께 조회한다.
        return playerService.getPlayer(id);
    }

    /** 선수의 현재 시각 이후 가장 가까운 예정 경기를 조회한다. */
    @GetMapping("/{id}/next-fixture")
    @Operation(summary = "선수 다음 경기 조회", description = "대회, 홈·원정 구분, 상대 팀과 킥오프 시각을 반환합니다.")
    public PlayerResponse.NextFixture getNextFixture(@PathVariable long id) {
        return playerService.getNextFixture(id);
    }

    /**
     * 선수의 경기별 가계산·보류·취소·확정 배당을 최근 10경기·이번 시즌·전체 범위로 조회한다.
     *
     * @param id 조회할 선수 ID
     * @param range 배당 조회 범위. 생략하면 최근 10경기
     * @param pageable 페이지 번호·크기
     * @return 경기 시작 시각이 최신인 순서의 배당 결과 페이지
     */
    @GetMapping("/{id}/dividend")
    @Operation(summary = "선수 배당 이력 조회", description = "RECENT_10, CURRENT_SEASON 또는 ALL 범위의 가계산·보류·취소·확정 결과를 조회합니다. 미정산 settledAt은 null입니다.")
    public Page<PlayerDividendResponse> getPlayerDividends(
            @PathVariable long id,
            @RequestParam(defaultValue = "RECENT_10") PlayerService.DividendRange range,
            @PageableDefault(size = 10) Pageable pageable
    ) {
        // 선택한 기간 범위 안에서 저장된 경기별 배당 결과를 조회한다.
        return playerService.getPlayerDividends(id, range, pageable);
    }
}
