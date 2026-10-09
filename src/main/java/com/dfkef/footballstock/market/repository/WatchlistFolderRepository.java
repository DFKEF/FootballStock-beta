package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.WatchlistFolder;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** 관심 종목 폴더 저장소. */
public interface WatchlistFolderRepository extends JpaRepository<WatchlistFolder, Long> {

    /** 회원의 폴더를 표시 순서, 같으면 ID 순으로 읽는다. 호출: {@code WatchlistService.getFolders}. */
    List<WatchlistFolder> findByMember_IdOrderBySortOrderAscIdAsc(Long memberId);

    /**
     * 회원의 폴더 중 표시 순서가 가장 뒤인 폴더를 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code WatchlistService.createFolder}(새 폴더 순서 = 이 폴더 순서 + 1).
     *
     * @param memberId 폴더 소유 회원 ID
     * @return 마지막 폴더. 회원가입 시 기본 폴더가 생성되므로 정상 회원이면 존재한다
     */
    Optional<WatchlistFolder> findTopByMember_IdOrderBySortOrderDescIdDesc(Long memberId);

    /** 회원 본인 소유일 때만 폴더를 찾는다. 다른 회원의 폴더면 빈 값이다. 호출: {@code WatchlistService.requireOwnedFolder}. */
    Optional<WatchlistFolder> findByIdAndMember_Id(Long id, Long memberId);
}
