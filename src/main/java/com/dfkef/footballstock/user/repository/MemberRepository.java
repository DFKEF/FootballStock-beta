package com.dfkef.footballstock.user.repository;

import com.dfkef.footballstock.user.domain.Member;

import java.util.List;
import java.util.Optional;

import com.dfkef.footballstock.user.domain.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

/** {@link Member} 저장소. 로그인, 가입 중복 검사, Refresh Token 재발급 때 회원 확인에 쓴다. */
public interface MemberRepository extends JpaRepository<Member, Long> {

    /** 관리자 공지의 수신자인 미탈퇴 일반 회원을 조회한다. 호출: {@code NotificationService.send}({@code ALL}). */
    List<Member> findByRoleAndWithdrawnAtIsNull(Role role);

    /**
     * 이메일·닉네임 부분 검색, 역할과 탈퇴 여부로 회원 페이지를 조회한다. 정렬은 호출자가 ID로 고정한다.
     * 조건 값이 {@code null}이면 그 조건은 적용하지 않는다. 검색어는 대소문자를 가리지 않는다.
     * 호출: {@code AdminMemberService.getMembers}.
     */
    @Query("""
            select member from Member member
            where (:q is null or lower(member.email) like lower(concat('%', :q, '%'))
                or lower(member.nickname) like lower(concat('%', :q, '%')))
              and (:role is null or member.role = :role)
              and (:withdrawn is null or (:withdrawn = true and member.withdrawnAt is not null)
                or (:withdrawn = false and member.withdrawnAt is null))
            """)
    Page<Member> findAdminMembers(
            @Param("q") String q, @Param("role") Role role, @Param("withdrawn") Boolean withdrawn,
            Pageable pageable);

    /**
     * 회원 행을 쓰기 락으로 읽는다. 같은 회원의 정보 변경·사진 변경·탈퇴·보너스를 한 줄로 세운다.
     * 호출: {@code AuthService}(내 정보·설정·비밀번호 변경, 탈퇴), {@code ProfileImageService}(업로드·삭제), {@code WalletService.claimDailyBonus}.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select member from Member member where member.id = :memberId")
    Optional<Member> findWithLockById(@Param("memberId") long memberId);

    /**
     * 지갑 락 뒤 현재 DB의 탈퇴 상태를 확인한다. ORM 캐시에 남은 회원 값으로 판단하지 않는다.
     * 호출: {@code OrderExecutor}(일반 회원 새 주문), {@code WalletService.claimDailyBonus}, {@code DividendService.settle}(지급 전).
     */
    default boolean isWithdrawnWithLock(long memberId) {
        return findWithdrawalFlagWithLock(memberId) != 0L;
    }

    /**
     * 회원 행을 잠그고 탈퇴 여부를 DB의 숫자로 읽는다. 호출: {@link #isWithdrawnWithLock}.
     * MySQL의 IS NOT NULL 결과는 Boolean이 아니라 숫자로 반환되므로 조회와 판단을 나눈다.
     *
     * @param memberId 탈퇴 여부를 확인할 회원 ID
     * @return 미탈퇴는 0, 탈퇴는 1
     */
    @Query(value = "SELECT withdrawn_at IS NOT NULL FROM member WHERE id = :memberId FOR UPDATE", nativeQuery = true)
    long findWithdrawalFlagWithLock(@Param("memberId") long memberId);

    /** 로그인할 때 이메일로 회원을 찾는다({@code AuthService.login}). */
    Optional<Member> findByEmail(String email);

    /** 가입 전 이메일 중복 검사({@code AuthService.signup}). 동시에 가입하면 DB UNIQUE 제약이 최종으로 막는다. */
    boolean existsByEmail(String email);

    /** 가입 전 닉네임 중복 검사({@code AuthService.signup}). nickname도 UNIQUE다. */
    boolean existsByNickname(String nickname);

    /** 역할로 회원 목록을 찾는다. 현재 운영 코드에서 호출하는 곳은 없다(봇 순회는 {@code BotConfigRepository}로 한다). */
    List<Member> findByRole(Role role);
}
