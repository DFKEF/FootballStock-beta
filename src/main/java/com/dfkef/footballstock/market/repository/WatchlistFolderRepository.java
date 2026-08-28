package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.WatchlistFolder;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** 관심 종목 폴더 저장소. */
public interface WatchlistFolderRepository extends JpaRepository<WatchlistFolder, Long> {

    List<WatchlistFolder> findByMember_IdOrderBySortOrderAscIdAsc(Long memberId);

    /**
     * 회원의 폴더 중 표시 순서가 가장 뒤인 폴더를 조회한다.
     *
     * @param memberId 폴더 소유 회원 ID
     * @return 마지막 폴더. 회원가입 시 기본 폴더가 생성되므로 정상 회원이면 존재한다
     */
    Optional<WatchlistFolder> findTopByMember_IdOrderBySortOrderDescIdDesc(Long memberId);

    Optional<WatchlistFolder> findByIdAndMember_Id(Long id, Long memberId);
}
