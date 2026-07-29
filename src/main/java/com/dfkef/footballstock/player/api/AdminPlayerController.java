package com.dfkef.footballstock.player.api;

import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.service.ListingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 관리자용 선수 상장·봇 강도 조절 API (§9.1). */
@RestController
@RequestMapping("/api/admin/players")
@RequiredArgsConstructor
public class AdminPlayerController {

    private final ListingService listingService;

    /**
     * 선수를 신규 상장한다.
     *
     * @param request API-Football 선수 ID·표시 정보·몸값
     * @return 생성된 선수 ID
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public long listPlayer(@Valid @RequestBody ListingRequest request) {
        return listingService.listPlayer(request);
    }

    /**
     * 선수별 봇 참여 강도를 변경한다.
     *
     * @param id 대상 선수 ID
     * @param value {@code HIGH}, {@code LOW}, {@code OFF} 중 하나
     */
    @PatchMapping("/{id}/bot-intensity")
    public void changeBotIntensity(@PathVariable long id, @RequestParam String value) {
        listingService.changeBotIntensity(id, value);
    }
}
