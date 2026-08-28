package com.dfkef.footballstock.user.api;

import com.dfkef.footballstock.user.dto.NotificationResponse;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 내 알림 조회·읽음·삭제 API (D47). */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    /**
     * 내 알림을 최신순으로 조회한다.
     * <p>
     * TODO 6단계: {@code NotificationService} 구현 후 연결한다.
     *
     * @return 내 알림 목록
     */
    @GetMapping
    public List<NotificationResponse> getMyNotifications() {
        throw new UnsupportedOperationException("TODO 6단계");
    }

    /** @return 읽지 않은 내 알림 수 */
    @GetMapping("/unread-count")
    public long getUnreadCount() {
        throw new UnsupportedOperationException("TODO 6단계");
    }

    /**
     * 내 알림 한 건을 읽음 처리한다.
     *
     * @param id 읽을 알림 ID
     */
    @PatchMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@PathVariable long id) {
        throw new UnsupportedOperationException("TODO 6단계");
    }

    /**
     * 내 알림 한 건을 삭제한다.
     *
     * @param id 삭제할 알림 ID
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        throw new UnsupportedOperationException("TODO 6단계");
    }

    /** 내 알림을 모두 삭제한다. */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAll() {
        throw new UnsupportedOperationException("TODO 6단계");
    }
}
