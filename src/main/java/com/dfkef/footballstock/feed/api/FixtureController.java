package com.dfkef.footballstock.feed.api;

import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.dto.FixtureResponse.DividendPlayer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 저장된 경기 배당 결과의 공개 조회 API. 조회 중 계산·저장·지급하지 않는다. */
@RestController
@RequestMapping("/api/fixtures")
@RequiredArgsConstructor
@Tag(name = "경기", description = "경기별 가계산·확정 배당 결과 조회")
public class FixtureController {

    private final DividendService dividendService;

    /**
     * 경기 명단 전체의 저장된 배당 결과를 선수 ID 오름차순으로 반환한다.
     *
     * @param fixtureId 내부 경기 ID
     * @return FT 전에는 빈 목록, 종료 후에는 선수별 결과. 미정산 완료 시각과 없는 결과 금액은 null
     */
    @GetMapping("/{fixtureId}/dividend")
    @Operation(summary = "경기별 배당 조회", description = "로그인 없이 저장된 가계산·확정 결과를 조회합니다. FT 전에는 빈 목록을 반환합니다.")
    public List<DividendPlayer> getFixtureDividends(@PathVariable long fixtureId) {
        return dividendService.getFixtureDividends(fixtureId);
    }
}
