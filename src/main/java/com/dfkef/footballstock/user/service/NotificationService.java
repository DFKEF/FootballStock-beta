package com.dfkef.footballstock.user.service;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.user.domain.Notification;
import com.dfkef.footballstock.user.dto.NotificationResponse;
import com.dfkef.footballstock.user.repository.NotificationRepository;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 회원에게 저장된 알림의 조회·읽음·삭제를 처리한다. */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final Clock clock;

    /** 회원의 알림을 최신순으로 반환한다. */
    public List<NotificationResponse> getNotifications(long memberId) {
        return notificationRepository.findByMemberIdOrderByCreatedAtDescIdDesc(memberId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /** 회원이 아직 읽지 않은 알림 수를 반환한다. */
    public long getUnreadCount(long memberId) {
        return notificationRepository.countByMemberIdAndReadAtIsNull(memberId);
    }

    /** 소유권을 확인한 뒤 알림 한 건의 최초 읽음 시각을 기록한다. */
    @Transactional
    public void read(long memberId, long notificationId) {
        Notification notification = requireOwnedNotification(memberId, notificationId);
        notification.markAsRead(clock.instant());
        log.debug("Notification marked as read. memberId={}, notificationId={}", memberId, notificationId);
    }

    /** 소유권을 확인한 뒤 알림 한 건을 실제 삭제한다. */
    @Transactional
    public void delete(long memberId, long notificationId) {
        Notification notification = requireOwnedNotification(memberId, notificationId);
        notificationRepository.delete(notification);
        log.info("Notification deleted. memberId={}, notificationId={}", memberId, notificationId);
    }

    /** 회원이 소유한 알림을 모두 실제 삭제한다. */
    @Transactional
    public void deleteAll(long memberId) {
        notificationRepository.deleteAllByMemberId(memberId);
        log.info("All notifications deleted. memberId={}", memberId);
    }

    private Notification requireOwnedNotification(long memberId, long notificationId) {
        return notificationRepository.findByIdAndMemberId(notificationId, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOTIFICATION_NOT_FOUND));
    }

    private NotificationResponse toResponse(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getType().name(),
                notification.getTitle(),
                notification.getMessage(),
                notification.getAmountUnit(),
                notification.getReadAt(),
                notification.getCreatedAt());
    }
}
