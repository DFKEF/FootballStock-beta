package com.dfkef.footballstock.user.dto;

import java.time.Instant;
import java.util.List;

/** 관리자 회원·봇 조회 응답. 비밀번호 해시와 전략 파라미터는 공개하지 않는다. */
public final class AdminMemberResponse {
    private AdminMemberResponse() {
    }

    /** 회원 목록과 페이지 메타데이터. page는 0부터 시작한다. */
    public record Members(
            List<Member> content,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }

    /**
     * 회원의 기본 정보와 예약 현금을 포함하는 자산 요약(pt).
     *
     * @param withdrawnAt 탈퇴 시각. 탈퇴하지 않았으면 {@code null}
     * @param balancePt 가용 현금(pt, 내림)
     * @param lockedBalancePt 주문에 묶인 현금(pt, 내림)
     * @param totalAssetPt 예약분까지 포함한 총자산(pt, 내림)
     */
    public record Member(
            long id,
            String email,
            String nickname,
            String role,
            Instant createdAt,
            Instant withdrawnAt,
            long balancePt,
            long lockedBalancePt,
            long totalAssetPt
    ) {
    }

    /** 봇 목록과 페이지 메타데이터. page는 0부터 시작한다. */
    public record Bots(
            List<Bot> content,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }

    /** 봇 담당 종목·전략·생명주기와 공통 회원 자산 요약. */
    public record Bot(
            Member member,
            long playerId,
            String playerName,
            String strategy,
            String status,
            Instant statusChangedAt
    ) {
    }
}
