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

@RestController
@RequestMapping("/api/admin/players")
@RequiredArgsConstructor
public class AdminPlayerController {

    private final ListingService listingService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public long listPlayer(@Valid @RequestBody ListingRequest request) {
        return listingService.listPlayer(request);
    }

    @PatchMapping("/{id}/bot-intensity")
    public void changeBotIntensity(@PathVariable long id, @RequestParam String value) {
        listingService.changeBotIntensity(id, value);
    }
}
