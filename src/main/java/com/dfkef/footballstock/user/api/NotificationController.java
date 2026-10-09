package com.dfkef.footballstock.user.api;

import com.dfkef.footballstock.user.dto.NotificationResponse;
import com.dfkef.footballstock.user.dto.NotificationSendRequest;
import jakarta.validation.Valid;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.user.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * 내 알림 조회·읽음·삭제와 관리자 공지 발송 API({@code /api/notifications}, D47).
 * <p>
 * 모든 요청은 로그인이 필요하다. 회원 ID는 요청 값이 아니라 토큰에서 꺼내므로 다른 회원의 알림에는 접근할 수 없다.
 */
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
@Tag(name = "알림", description = "내 알림 조회·읽음·삭제")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class NotificationController {

    private final NotificationService notificationService;

    /** 관리자 공지를 전체 일반 회원·특정 선수 보유자·특정 일반 회원에게 발송한다. {@code SecurityConfig}가 이 POST만 관리자로 제한한다. */
    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "관리자 알림 발송")
    public void send(@Valid @RequestBody NotificationSendRequest request) {
        notificationService.send(request);
    }

    /**
     * 내 알림을 최신순으로 조회한다.
     * @param memberId JWT에서 확인한 회원 ID
     * @return 내 알림 목록
     */
    @GetMapping
    @Operation(summary = "내 알림 목록 조회", description = "내 알림을 생성 시각과 ID 기준 최신순으로 반환합니다.")
    public List<NotificationResponse> getMyNotifications(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId
    ) {
        return notificationService.getNotifications(memberId);
    }

    /**
     * 읽지 않은 내 알림 수를 조회한다(헤더 알림 표시용).
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @return 읽지 않은 내 알림 수
     */
    @GetMapping("/unread-count")
    @Operation(summary = "미읽음 알림 수 조회", description = "내 알림 중 readAt이 없는 행의 수를 반환합니다.")
    public long getUnreadCount(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId
    ) {
        return notificationService.getUnreadCount(memberId);
    }

    /**
     * 내 알림 한 건을 읽음 처리한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param id 읽을 알림 ID
     */
    @PatchMapping("/{id}/read")
    @Operation(summary = "알림 읽음 처리", description = "내 알림 한 건에 최초 읽음 시각을 기록합니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @PathVariable long id
    ) {
        notificationService.read(memberId, id);
    }

    /**
     * 내 알림 한 건을 삭제한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param id 삭제할 알림 ID
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "알림 삭제", description = "내 알림 한 건을 실제 삭제합니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @PathVariable long id
    ) {
        notificationService.delete(memberId, id);
    }

    /**
     * 내 알림을 모두 삭제한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     */
    @DeleteMapping
    @Operation(summary = "알림 전체 삭제", description = "내 알림 행을 모두 실제 삭제합니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAll(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId
    ) {
        notificationService.deleteAll(memberId);
    }
}
