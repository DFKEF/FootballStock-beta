package com.dfkef.footballstock.user.repository;

import com.dfkef.footballstock.user.domain.MemberSettings;
import org.springframework.data.jpa.repository.JpaRepository;

/** 회원별 알림·화면 설정을 조회·저장한다. 회원 ID가 기본 키다. 쓰는 곳: {@code AuthService}, {@code NotificationService}. */
public interface MemberSettingsRepository extends JpaRepository<MemberSettings, Long> {
}
