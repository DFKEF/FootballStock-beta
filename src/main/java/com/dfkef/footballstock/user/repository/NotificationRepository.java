package com.dfkef.footballstock.user.repository;

import com.dfkef.footballstock.user.domain.Notification;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** 회원별 알림 조회·읽음·삭제 저장소. */
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findByMemberIdOrderByCreatedAtDescIdDesc(Long memberId);

    long countByMemberIdAndReadAtIsNull(Long memberId);

    Optional<Notification> findByIdAndMemberId(Long id, Long memberId);

    void deleteAllByMemberId(Long memberId);
}
