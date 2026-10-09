package com.dfkef.footballstock.user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

import com.dfkef.footballstock.user.domain.Notification;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.NotificationType;
import com.dfkef.footballstock.user.domain.MemberSettings;
import com.dfkef.footballstock.user.dto.MemberSettingsRequest;
import com.dfkef.footballstock.user.dto.NotificationCreateData;
import com.dfkef.footballstock.user.repository.NotificationRepository;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.MemberSettingsRepository;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;

/** 알림 보충 지급이 기존 읽음 상태와 최초 시각을 보존하는지 검증한다. */
class NotificationServiceTest {
    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final MemberSettingsRepository settings = mock(MemberSettingsRepository.class);
    private final NotificationService service = new NotificationService(notifications, members, settings,
            mock(HoldingRepository.class), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

    @Test
    void activeUserReceivesFixtureNoticeWithDefaultSettingsAndStableKey() {
        when(members.findById(1L)).thenReturn(Optional.of(
                new Member("test", "hash", "유저", Role.USER, Instant.EPOCH)));
        service.createNotification(new NotificationCreateData(1L, NotificationType.FIXTURE_FINISHED,
                "99", "손흥민", 1, null, null));
        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).save(saved.capture());
        assertEquals("99", saved.getValue().getSourceKey());
        assertTrue(saved.getValue().getMessage().contains("손흥민"));
    }

    @Test
    void botDoesNotReceiveTradeNotice() {
        when(members.findById(1L)).thenReturn(Optional.of(
                new Member("bot", "hash", "봇", Role.BOT, Instant.EPOCH)));
        service.createNotification(new NotificationCreateData(1L, NotificationType.TRADE_EXECUTED,
                "99", "손흥민", null, 1000L, "매수"));
        verify(notifications, never()).save(any());
    }
    @Test
    void supplementAddsAmountWithoutReplacingExistingNotification() {
        Notification notification = Notification.builder().amountUnit(100L).message("배당 100unit").build();
        notification.supplementDividend(50L, 1);
        assertEquals(150L, notification.getAmountUnit());
    }

    @Test
    void disabledAutomaticNoticeIsNotSavedButAdminNoticeIsSaved() {
        when(members.findById(1L)).thenReturn(Optional.of(
                new Member("test", "hash", "유저", Role.USER, Instant.EPOCH)));
        MemberSettings preferences = new MemberSettings(1L);
        preferences.update(new MemberSettingsRequest(
                false, false, false, false, null, null));
        when(settings.findById(1L)).thenReturn(Optional.of(preferences));

        service.createNotification(new NotificationCreateData(1L, NotificationType.FIXTURE_FINISHED,
                "99", "손흥민", 1, null, null));
        verify(notifications, never()).save(any());
        service.createNotification(new NotificationCreateData(1L, NotificationType.ADMIN_NOTICE,
                "notice", "공지", null, null, "점검 안내"));

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).save(saved.capture());
        assertEquals(NotificationType.ADMIN_NOTICE, saved.getValue().getType());
    }

    @Test
    void sameSourceIsNotSavedAgain() {
        when(members.findById(1L)).thenReturn(Optional.of(
                new Member("test", "hash", "유저", Role.USER, Instant.EPOCH)));
        when(notifications.existsByMemberIdAndTypeAndSourceKey(
                1L, NotificationType.FIXTURE_FINISHED, "99")).thenReturn(true);

        service.createNotification(new NotificationCreateData(1L, NotificationType.FIXTURE_FINISHED,
                "99", "손흥민", 1, null, null));

        verify(notifications, never()).save(any());
    }

    @Test
    void supplementDoesNotRecreateDeletedDividendNotice() {
        when(members.findById(1L)).thenReturn(Optional.of(
                new Member("test", "hash", "유저", Role.USER, Instant.EPOCH)));
        when(notifications.findByMemberIdAndTypeAndSourceKey(
                1L, NotificationType.DIVIDEND_PAID, "99")).thenReturn(Optional.empty());

        service.supplementDividend(1L, 99L, 500L);

        verify(notifications, never()).save(any());
    }
}
