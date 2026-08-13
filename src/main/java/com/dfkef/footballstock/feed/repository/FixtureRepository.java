package com.dfkef.footballstock.feed.repository;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface FixtureRepository extends JpaRepository<Fixture, Long> {

    /**
     * 지정 provider의 폴링 대상 경기를 킥오프 시간창 안에서 조회한다.
     *
     * @param provider 수집 provider
     * @param statusList 폴링할 경기 상태
     * @param kickoffFrom 킥오프 시간창 시작
     * @param kickoffTo 킥오프 시간창 끝
     * @return 상태·시간 조건에 맞는 경기 목록
     */
    List<Fixture> findByProviderAndStatusInAndKickoffAtBetween(
            String provider,
            List<FixtureStatus> statusList,
            Instant kickoffFrom,
            Instant kickoffTo
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Fixture> findWithLockById(Long id);
}
