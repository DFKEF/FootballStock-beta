package com.dfkef.footballstock.user.api;

import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.domain.BotStrategyType;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.dto.AdminMemberResponse;
import com.dfkef.footballstock.user.service.AdminMemberService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 보안 설정의 /api/admin 관리자 권한으로 보호되는 회원·봇 조회 API. 상태를 변경하지 않는다. */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
@Validated
@Tag(name = "관리자 - 회원", description = "회원·봇과 예약분을 포함한 자산 조회")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class AdminMemberController {
    private final AdminMemberService adminMemberService;

    /** 이메일·닉네임, 역할, 탈퇴 여부로 회원을 검색한다. page 기본 0, size 기본 20·최대 100. */
    @GetMapping("/members")
    @Operation(summary = "관리자 회원 목록 조회")
    public AdminMemberResponse.Members getMembers(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Role role,
            @RequestParam(required = false) Boolean withdrawn,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return adminMemberService.getMembers(q, role, withdrawn, page, size);
    }

    /** 담당 종목·전략·생명주기를 검색한다. 페이지 전체의 자산을 일괄 평가한다. */
    @GetMapping("/bots")
    @Operation(summary = "관리자 봇 목록 조회")
    public AdminMemberResponse.Bots getBots(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long playerId,
            @RequestParam(required = false) BotStrategyType strategy,
            @RequestParam(required = false) BotLifecycleStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return adminMemberService.getBots(q, playerId, strategy, status, page, size);
    }
}
