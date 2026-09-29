package com.dfkef.footballstock.user.repository;

import com.dfkef.footballstock.user.domain.Notification;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** 회원별 알림 조회·읽음·삭제 저장소. */
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /** 회원 알림을 최신순으로. 생성 시각이 같으면 ID가 큰(나중에 저장한) 알림이 먼저다. */
    List<Notification> findByMemberIdOrderByCreatedAtDescIdDesc(Long memberId);

    /** 읽지 않은({@code readAt}이 비어 있는) 알림 수. */
    long countByMemberIdAndReadAtIsNull(Long memberId);

    /** 알림 ID와 회원 ID를 함께 조건으로 걸어, 남의 알림을 읽거나 지우지 못하게 한다. */
    Optional<Notification> findByIdAndMemberId(Long id, Long memberId);

    /** 회원 알림 전체 삭제. 이름으로 만든 삭제 메서드라 행을 먼저 읽은 뒤 한 건씩 지운다(호출 쪽 트랜잭션 필요). */
    void deleteAllByMemberId(Long memberId);
}
