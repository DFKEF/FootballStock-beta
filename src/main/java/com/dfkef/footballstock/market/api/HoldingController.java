package com.dfkef.footballstock.market.api;

import com.dfkef.footballstock.market.dto.HoldingQueryResponse;
import com.dfkef.footballstock.market.service.HoldingQueryService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 내 보유 종목과 평가 결과 조회 API. */
@RestController
@RequestMapping("/api/holdings")
@RequiredArgsConstructor
public class HoldingController {

    private final HoldingQueryService holdingQueryService;

    /**
     * 내 보유 종목을 조회한다.
     *
     * @return 선수별 보유 수량·평단·평가손익·누적 배당
     */
    @GetMapping
    public List<HoldingQueryResponse.Holding> getMyHoldings() {
        return holdingQueryService.getMyHoldings(currentMemberId());
    }

    /**
     * 현재 요청의 인증된 회원 ID를 꺼낸다.
     * <p>
     * TODO 7단계: {@code SecurityContext}에서 꺼내기.
     *
     * @return 인증된 회원 ID
     */
    private long currentMemberId() {
        throw new UnsupportedOperationException("TODO 7단계");
    }
}
