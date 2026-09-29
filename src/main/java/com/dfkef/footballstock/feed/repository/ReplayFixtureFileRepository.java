package com.dfkef.footballstock.feed.repository;

import com.dfkef.footballstock.feed.domain.ReplayFixtureFile;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;

/** 업로드로 보관한 리플레이 경기 JSON을 보관 파일 이름으로 찾는 저장소. */
public interface ReplayFixtureFileRepository extends JpaRepository<ReplayFixtureFile, Long> {

    /** 최근 업로드한 순서로 보관 파일을 조회한다. */
    List<ReplayFixtureFile> findAllByOrderByUploadedAtDescIdDesc();

    /**
     * 보관 파일 이름으로 리플레이 경기 JSON을 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code ReplayFixtureFileService.upload}(같은 이름 재업로드 비교), {@code ReplayFixtureFileReader.read}.
     *
     * @param fileName {@code {externalFixtureId}.json} 형태의 보관 파일 이름
     * @return 보관된 파일. 없으면 빈 값
     */
    Optional<ReplayFixtureFile> findByFileName(String fileName);

    /**
     * 보관 파일 이름으로 파일 행을 쓰기 락과 함께 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code ReplayFixtureFileService.completeMissingFields}. 같은 파일을 동시에 보완할 때
     * 한쪽이 덮어쓴 내용을 다른 쪽이 모르고 다시 덮지 않도록 잠근 뒤 다시 비교한다.
     *
     * @param fileName 보관 파일 이름({@code {externalFixtureId}.json})
     * @return 잠근 파일 행, 없으면 빈 값
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ReplayFixtureFile> findWithLockByFileName(String fileName);
}
