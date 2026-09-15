package com.dfkef.footballstock.feed.repository;

import com.dfkef.footballstock.feed.domain.ReplayFixtureFile;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** 업로드로 보관한 리플레이 경기 JSON을 보관 파일 이름으로 찾는 저장소. */
public interface ReplayFixtureFileRepository extends JpaRepository<ReplayFixtureFile, Long> {

    /**
     * 보관 파일 이름으로 리플레이 경기 JSON을 조회한다.
     *
     * @param fileName {@code {externalFixtureId}.json} 형태의 보관 파일 이름
     * @return 보관된 파일. 없으면 빈 값
     */
    Optional<ReplayFixtureFile> findByFileName(String fileName);
}
