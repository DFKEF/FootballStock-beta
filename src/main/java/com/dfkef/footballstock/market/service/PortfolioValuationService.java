package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 예약 자산을 포함한 포트폴리오 평가를 담당한다.
 * <p>
 * <b>호출하는 곳</b> — {@code DailyAssetSnapshotService}(현재 평가·하루 마감), {@code AdminMemberService}, {@code WalletService}.
 */
@Service
@RequiredArgsConstructor
public class PortfolioValuationService {

    private final WalletRepository walletRepository;
    private final HoldingRepository holdingRepository;
    private final TradeRepository tradeRepository;
    private final PlayerRepository playerRepository;

    /**
     * 지정한 회원들의 총자산을 회원 ID별로 계산한다.
     * 지갑·보유를 일괄 조회하고 목록 전체에서 시세 조회를 공유한다. 예약 현금과 예약 수량을
     * 포함하며, 지갑이 누락된 회원은 단건 평가와 동일하게 실패한다.
     *
     * <p><b>호출하는 곳</b>: {@code AdminMemberService}(한 페이지), {@code DailyAssetSnapshotService}(평가 대상 전체).
     *
     * @param memberIdList 평가할 회원 ID 목록
     * @return 회원별 총자산(unit), 입력이 비어 있으면 빈 맵
     */
    @Transactional(readOnly = true)
    public Map<Long, Long> totalAssetUnits(List<Long> memberIdList) {
        if (memberIdList.isEmpty()) {
            return Map.of();
        }

        /*
            1단계: 목록 전체의 지갑과 보유를 먼저 읽고, 평가에 필요한 가격을 한 번에 조회한다
         */
        Map<Long, Wallet> walletMap = walletRepository.findAllById(memberIdList).stream()
                .collect(Collectors.toMap(Wallet::getMemberId, wallet -> wallet));
        List<Holding> holdingList = holdingRepository.findByMemberIdIn(memberIdList);
        Map<Long, List<Holding>> holdingMap = holdingList.stream()
                .collect(Collectors.groupingBy(Holding::getMemberId));
        Map<Long, Long> pricePtMap = getPricePtMap(holdingList);

        /*
            2단계: 엔티티 값은 현재 트랜잭션에서 읽어 예약분을 포함한 자산을 조립한다.
                  총자산 = (가용 + 예약 현금) + 보유 평가액
         */
        Map<Long, Long> totalAssetMap = new HashMap<>();
        for (Long memberId : memberIdList) {
            Wallet wallet = walletMap.get(memberId);
            if (wallet == null) {
                throw new IllegalStateException("wallet not found. memberId=" + memberId);
            }

            long cashUnit = Math.addExact(wallet.getBalance(), wallet.getLockedBalance());
            totalAssetMap.put(memberId, Math.addExact(cashUnit,
                    getHoldingValueUnit(holdingMap.getOrDefault(memberId, List.of()), pricePtMap)));
        }

        return totalAssetMap;
    }

    /**
     * 회원 한 명의 총자산을 계산한다 — {@code FORMULAS.md §7}의 총자산 행이 정본이다 (D18/D25).
     * <p>
     * 처리 순서:
     * <ol>
     *   <li>지갑에서 {@code balance + lockedBalance}로 현금을 읽는다
     *   <li>그 회원의 보유 종목을 한 번에 읽는다
     *   <li>종목별 평가 단가를 상장가로 채운 뒤 최근 체결가가 있는 종목만 덮는다
     *   <li>{@code quantity + lockedQuantity}에 단가를 곱해 보유 평가액을 더한다
     * </ol>
     * <b>예약분을 반드시 포함한다.</b> 가용분만 세면 전 재산을 매수 주문에 걸어
     * 가난한 척한 뒤 저자산 보너스를 받고 주문을 취소하는 악용이 열린다 (D25).
     * <p>
     * 종목 조회는 보유 목록에서 모은 ID로 {@code IN} 두 번만 친다 — 종목당 1콜을 피한다.
     *
     * @param memberId 대상 회원 ID
     * @return 예약분을 포함한 총자산(unit)
     */
    @Transactional(readOnly = true)
    public long totalAssetUnit(long memberId) {

        /*
            1단계: 현금을 읽는다.
                  예약된 금액도 아직 이 회원의 돈이라 함께 센다
         */
        Wallet wallet = walletRepository.findById(memberId)
                .orElseThrow(() -> new IllegalStateException("wallet not found. memberId=" + memberId));
        long cashUnit = Math.addExact(wallet.getBalance(), wallet.getLockedBalance());

        /*
            2단계: 보유 종목을 읽는다.
                  보유가 없으면 현금이 곧 총자산이라 시세 조회까지 가지 않는다
         */
        List<Holding> holdingList = holdingRepository.findByMemberId(memberId);
        if (holdingList.isEmpty()) {
            return cashUnit;
        }

        /*
            3단계: 종목별 평가 단가(pt)를 정한다.
                  상장가로 먼저 채우고 체결이 있는 종목만 최근 체결가로 덮는다 —
                  한 번도 체결되지 않은 종목이 값 없이 남지 않는다
         */
        Map<Long, Long> pricePtMap = getPricePtMap(holdingList);

        /*
            4단계: 보유 평가액을 더한다.
                  가격은 pt, 자산은 unit이라 곱하기 전에 Money로 단위를 맞춘다
         */
        long holdingValueUnit = getHoldingValueUnit(holdingList, pricePtMap);

        return Math.addExact(cashUnit, holdingValueUnit);
    }

    /**
     * 단건·일괄 평가가 공유하는 상장가와 최신 체결가 조회.
     * 상장가로 먼저 채우고 체결이 있는 종목만 최근 체결가로 덮는다. 호출: {@code totalAssetUnit}, {@link #totalAssetUnits}.
     */
    private Map<Long, Long> getPricePtMap(List<Holding> holdingList) {
        if (holdingList.isEmpty()) {
            return Map.of();
        }

        List<Long> playerIdList = holdingList.stream()
                .map(Holding::getPlayerId)
                .distinct()
                .toList();

        Map<Long, Long> pricePtMap = new HashMap<>(playerRepository.findAllById(playerIdList).stream()
                .collect(Collectors.toMap(Player::getId, Player::getListingPrice)));
        tradeRepository.findLatestByPlayerIdIn(playerIdList)
                .forEach(trade -> pricePtMap.put(trade.getPlayerId(), trade.getPrice()));

        return pricePtMap;
    }

    /** 단건·일괄 평가가 공유하는 예약 수량 포함 평가액 계산. ORM 값을 현재 스레드에서 읽는다. 호출: {@code totalAssetUnit}, {@link #totalAssetUnits}. */
    private long getHoldingValueUnit(List<Holding> holdingList, Map<Long, Long> pricePtMap) {
        return holdingList.stream()
                .mapToLong(holding -> Math.multiplyExact(
                        Money.ptToUnit(pricePtMap.get(holding.getPlayerId())),
                        Math.addExact(holding.getQuantity(), holding.getLockedQuantity())))
                .reduce(0L, Math::addExact);

    }
}
