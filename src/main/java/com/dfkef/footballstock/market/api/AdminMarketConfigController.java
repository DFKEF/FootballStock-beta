package com.dfkef.footballstock.market.api;

import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.dto.MarketConfigResponse;
import com.dfkef.footballstock.market.dto.MarketConfigUpdateRequest;

import com.dfkef.footballstock.global.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 시장 설정 조회·변경 API({@code /api/admin/market-config}). {@code ADMIN} 역할만 부를 수 있다({@code SecurityConfig}).
 * 검증과 저장 규칙은 {@code MarketConfigService}에 있다.
 */
@RestController
@RequestMapping("/api/admin/market-config")
@RequiredArgsConstructor
@Tag(name = "관리자 - 시장 설정")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class AdminMarketConfigController {
    private final MarketConfigService marketConfigService;

    /** 저장된 모든 설정과, 바꾸면 재시작이 필요한 키를 조회한다. */
    @GetMapping
    @Operation(summary = "시장 설정 조회")
    public MarketConfigResponse getSettings() {
        return marketConfigService.getSettings();
    }

    /** 이미 있는 설정 키 하나의 값을 바꾼다. 키는 경로에서, 값은 본문에서 받는다. */
    @PatchMapping("/{key}")
    @Operation(summary = "시장 설정 변경")
    public MarketConfigResponse updateSetting(@PathVariable String key, @RequestBody MarketConfigUpdateRequest request) {
        return marketConfigService.updateSetting(key, request.value());
    }
}
