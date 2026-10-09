package com.dfkef.footballstock.user.service;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.domain.BotStrategyType;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.market.service.PortfolioValuationService;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.dto.AdminMemberResponse;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import com.dfkef.footballstock.global.common.Money;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 회원·봇 조회를 조립한다. 자산 평가는 기존 시장 평가 서비스에 위임한다.
 * <p><b>왜 페이지 단위로 평가하나</b>: 회원마다 총자산을 따로 평가하면 한 페이지에 회원 수만큼 지갑·보유·시세 조회가 반복된다.
 * 그래서 페이지를 먼저 확정하고, 그 페이지 회원 ID를 {@code PortfolioValuationService.totalAssetUnits}에 한 번에 넘긴다.
 * <p><b>호출하는 곳</b>: {@code AdminMemberController}({@code GET /api/admin/members}, {@code GET /api/admin/bots}).
 */
@Service
@RequiredArgsConstructor
public class AdminMemberService {
    private final MemberRepository memberRepository;
    private final WalletRepository walletRepository;
    private final BotConfigRepository botConfigRepository;
    private final PortfolioValuationService portfolioValuationService;

    /**
     * 회원 필터와 ID 순서로 조회한 한 페이지의 기본 정보·현금·총자산을 반환한다.
     * 빈 검색어는 조건 없음이며 자산 조회는 페이지의 회원 ID 전체를 일괄 전달한다.
     *
     * @param q 이메일·닉네임 부분 검색어
     * @param role 역할, 제한하지 않으면 null
     * @param withdrawn 탈퇴 여부, 모두 조회하면 null
     * @param page 0 기반 페이지
     * @param size 페이지 크기(1~100)
     * @return 회원 목록과 페이지 메타데이터
     */
    @Transactional(readOnly = true)
    public AdminMemberResponse.Members getMembers(String q, Role role, Boolean withdrawn, int page, int size) {
        /*
            1단계: 검색 조건으로 회원 페이지를 확정한다
         */
        PageRequest pageRequest = pageRequest(page, size, "id");
        Page<Member> memberPage = memberRepository.findAdminMembers(normalizeQuery(q), role, withdrawn, pageRequest);

        /*
            2단계: 해당 회원들의 자산만 일괄 조회해 응답으로 바꾼다.
                  변환 결과는 Map이라 페이지 순서(ID 순)대로 다시 꺼낸다
         */
        List<Long> memberIdList = memberPage.getContent().stream()
                .map(Member::getId)
                .toList();

        Map<Long, AdminMemberResponse.Member> memberResponseMap = getMemberResponses(memberPage.getContent(), memberIdList);

        List<AdminMemberResponse.Member> content = memberIdList.stream()
                .map(memberResponseMap::get)
                .toList();

        return new AdminMemberResponse.Members(content, page, size, memberPage.getTotalElements(), memberPage.getTotalPages());
    }

    /**
     * 담당 선수·전략·상태로 조회한 한 페이지의 봇 설정·회원 자산을 반환한다.
     * 회원·선수는 페이지 조회에서 함께 읽어 추가 지연 로딩을 피한다.
     *
     * @param q 이메일·닉네임 부분 검색어
     * @param playerId 담당 선수, 제한하지 않으면 null
     * @param strategy 전략, 제한하지 않으면 null
     * @param status 생명주기, 제한하지 않으면 null
     * @param page 0 기반 페이지
     * @param size 페이지 크기(1~100)
     * @return 봇 목록과 페이지 메타데이터
     */
    @Transactional(readOnly = true)
    public AdminMemberResponse.Bots getBots(String q, Long playerId, BotStrategyType strategy,
                                          BotLifecycleStatus status, int page, int size) {
        /*
            1단계: 봇 한 페이지에 회원·선수를 함께 읽는다
         */
        PageRequest pageRequest = pageRequest(page, size, "botId");
        Page<BotConfig> botPage = botConfigRepository.findAdminBots(normalizeQuery(q), playerId, strategy, status, pageRequest);

        /*
            2단계: 같은 회원 평가 경로로 봇 회원들의 현금과 총자산을 조회한다
         */
        List<Member> memberList = botPage.getContent().stream()
                .map(BotConfig::getMember)
                .toList();
        List<Long> memberIdList = memberList.stream()
                .map(Member::getId)
                .toList();

        Map<Long, AdminMemberResponse.Member> memberResponseMap = getMemberResponses(memberList, memberIdList);

        /*
            3단계: 봇 설정과 회원 자산을 묶어 응답으로 만든다
         */
        List<AdminMemberResponse.Bot> content = botPage.getContent().stream()
                .map(bot -> new AdminMemberResponse.Bot(
                        memberResponseMap.get(bot.getMember().getId()),
                        bot.getPlayer().getId(),
                        bot.getPlayer().getName(),
                        bot.getStrategy().name(),
                        bot.getStatus().name(),
                        bot.getStatusChangedAt()))
                .toList();

        return new AdminMemberResponse.Bots(content, page, size, botPage.getTotalElements(), botPage.getTotalPages());
    }

    /**
     * 두 관리자 목록이 공유하는 회원·지갑·총자산 응답 변환. JPA 접근은 현재 스레드에서 끝낸다.
     * <p>금액은 unit에서 pt로 내림해 응답한다. 지갑이나 총자산이 없는 회원은 데이터가 깨진 것이라 실패한다.
     * 호출: {@link #getMembers}, {@link #getBots}.
     *
     * @return 회원 ID별 응답
     */
    private Map<Long, AdminMemberResponse.Member> getMemberResponses(List<Member> memberList, List<Long> memberIdList) {
        if (memberIdList.isEmpty()) {
            return Map.of();
        }

        // 페이지 회원의 지갑과 총자산을 한 번씩 일괄로 읽는다.
        Map<Long, Wallet> walletMap = walletRepository.findAllById(memberIdList).stream()
                .collect(Collectors.toMap(Wallet::getMemberId, wallet -> wallet));
        Map<Long, Long> totalAssetMap = portfolioValuationService.totalAssetUnits(memberIdList);

        return memberList.stream().collect(Collectors.toMap(Member::getId, member -> {
            Wallet wallet = walletMap.get(member.getId());
            if (wallet == null || !totalAssetMap.containsKey(member.getId())) {
                throw new IllegalStateException("member assets not found. memberId=" + member.getId());
            }

            return new AdminMemberResponse.Member(
                    member.getId(),
                    member.getEmail(),
                    member.getNickname(),
                    member.getRole().name(),
                    member.getCreatedAt(),
                    member.getWithdrawnAt(),
                    Money.unitToPtFloor(wallet.getBalance()),
                    Money.unitToPtFloor(wallet.getLockedBalance()),
                    Money.unitToPtFloor(totalAssetMap.get(member.getId())));
        }));
    }

    /** 모든 관리자 목록은 0 기반 페이지와 최대 100건을 적용한다. 정렬은 ID 오름차순으로 고정한다. */
    private PageRequest pageRequest(int page, int size, String idProperty) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("page must be nonnegative and size must be between 1 and 100");
        }
        return PageRequest.of(page, size, Sort.by(idProperty));
    }

    /** 빈 검색어를 선택 조건 없음으로 통일한다. */
    private String normalizeQuery(String q) {
        return q == null || q.isBlank() ? null : q.strip();
    }
}
