package com.dfkef.footballstock.user.repository;

import com.dfkef.footballstock.user.domain.Member;

import java.util.List;
import java.util.Optional;

import com.dfkef.footballstock.user.domain.Role;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberRepository extends JpaRepository<Member, Long> {

    Optional<Member> findByEmail(String email);

    boolean existsByEmail(String email);

    // 닉네임 중복 검사 — nickname도 UNIQUE라 가입 시 필요
    boolean existsByNickname(String nickname);

    // 봇 목록 조회 — BotEngine이 봇들 돌릴 때
    List<Member> findByRole(Role role);
}
