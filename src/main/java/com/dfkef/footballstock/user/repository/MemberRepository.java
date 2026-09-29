package com.dfkef.footballstock.user.repository;

import com.dfkef.footballstock.user.domain.Member;

import java.util.List;
import java.util.Optional;

import com.dfkef.footballstock.user.domain.Role;
import org.springframework.data.jpa.repository.JpaRepository;

/** {@link Member} 저장소. 로그인, 가입 중복 검사, Refresh Token 재발급 때 회원 확인에 쓴다. */
public interface MemberRepository extends JpaRepository<Member, Long> {

    /** 로그인할 때 이메일로 회원을 찾는다({@code AuthService.login}). */
    Optional<Member> findByEmail(String email);

    /** 가입 전 이메일 중복 검사({@code AuthService.signup}). 동시에 가입하면 DB UNIQUE 제약이 최종으로 막는다. */
    boolean existsByEmail(String email);

    /** 가입 전 닉네임 중복 검사({@code AuthService.signup}). nickname도 UNIQUE다. */
    boolean existsByNickname(String nickname);

    /** 역할로 회원 목록을 찾는다. 현재 운영 코드에서 호출하는 곳은 없다(봇 순회는 {@code BotConfigRepository}로 한다). */
    List<Member> findByRole(Role role);
}
