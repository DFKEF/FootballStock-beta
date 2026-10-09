package com.dfkef.footballstock.user.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.auth.JwtTokenProvider;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.global.storage.FileStorage;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.dto.OrderResponse;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.WatchlistFolderRepository;
import com.dfkef.footballstock.market.service.MatchingEngine;
import com.dfkef.footballstock.market.service.OrderExecutor;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.market.service.OrderValidator;
import com.dfkef.footballstock.market.service.PortfolioValuationService;
import com.dfkef.footballstock.market.service.TradeSettler;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.dto.SignupRequest;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import com.dfkef.footballstock.user.service.AuthService;
import com.dfkef.footballstock.user.service.NotificationService;
import com.dfkef.footballstock.user.service.ProfileImageService;
import com.dfkef.footballstock.user.service.WalletService;
import java.sql.Timestamp;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/** 테스트 밖에서 커밋한 초기 데이터와 실제 서비스 프록시로 자금 원자성·중복 수령을 확인한다. */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers
@Import({
        AuthService.class, WalletService.class, ProfileImageService.class,
        MarketConfigService.class, PortfolioValuationService.class,
        OrderService.class, OrderExecutor.class, OrderValidator.class,
        MatchingEngine.class, TradeSettler.class, NotificationService.class,
        UserFundsIntegrationTest.FundsTestConfig.class
})
class UserFundsIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-10-01T12:00:00Z");
    private static final String EMAIL = "funds@example.com";
    private static final String PASSWORD = "actual-bcrypt-password";
    private static final long SEED_UNIT = 100_000_000L;
    private static final long PLAYER_ID = 901L;

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withCommand("--log-bin-trust-function-creators=1");

    @Autowired private AuthService authService;
    @Autowired private WalletService walletService;
    @Autowired private OrderService orderService;
    @Autowired private MemberRepository members;
    @Autowired private WalletRepository wallets;
    @Autowired private WatchlistFolderRepository folders;
    @Autowired private OrderRepository orders;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private FaultAfterRecordLedger ledger;
    @Autowired private MutableClock clock;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private ProfileImageService profileImageService;
    @Autowired private FileStorage fileStorage;

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        ledger.clearFault();
        org.mockito.Mockito.reset(fileStorage);
        assertTrue(AopUtils.isAopProxy(authService));
        assertTrue(AopUtils.isAopProxy(walletService));
        assertTrue(AopUtils.isAopProxy(orderService));
        jdbc.execute("TRUNCATE TABLE account_transaction");
        for (String table : List.of("notification", "trade", "orders", "holding", "watchlist_folder_item",
                "watchlist_folder", "member_settings", "member_daily_asset_snapshot", "wallet", "player", "member")) {
            jdbc.execute("DELETE FROM " + table);
        }
    }

    @Test
    void signupCommitsMemberWalletDefaultFolderAndBalancedSeed() {
        authService.signup(new SignupRequest(EMAIL, PASSWORD, "funds"));

        Member member = members.findByEmail(EMAIL).orElseThrow();
        assertEquals(Role.USER, member.getRole());
        assertEquals(NOW, member.getCreatedAt());
        assertNotEquals(PASSWORD, member.getPasswordHash());
        assertTrue(passwordEncoder.matches(PASSWORD, member.getPasswordHash()));
        assertEquals(SEED_UNIT, wallets.findById(member.getId()).orElseThrow().getBalance());
        assertEquals(0L, wallets.findById(member.getId()).orElseThrow().getLockedBalance());
        var folderList = folders.findByMember_IdOrderBySortOrderAscIdAsc(member.getId());
        assertEquals(1, folderList.size());
        assertEquals("기본", folderList.getFirst().getName());
        assertEquals(0, folderList.getFirst().getSortOrder());
        assertCashGroup(TransactionReason.SEED, member.getId(), SEED_UNIT,
                AccountType.BONUS_POOL, -SEED_UNIT);
    }

    @Test
    void failureAfterSeedRowsWereWrittenRollsBackWholeSignup() {
        ledger.failAfterRecord(TransactionReason.SEED);

        assertThrows(InjectedLedgerFailure.class,
                () -> authService.signup(new SignupRequest(EMAIL, PASSWORD, "funds")));

        assertEquals(2, ledger.rowsObservedBeforeFault());
        assertFalse(members.existsByEmail(EMAIL));
        assertEquals(0L, members.count());
        assertEquals(0L, wallets.count());
        assertEquals(0L, folders.count());
        assertEquals(0, count("account_transaction"));
    }

    @Test
    void profileReplacementAndRepeatedDeletionCleanFilesAfterActualDatabaseCommit() throws IOException {
        long memberId = seedFundedMember(12_000_000L);
        assertTrue(AopUtils.isAopProxy(profileImageService));
        MockMultipartFile image = pngUpload();
        profileImageService.upload(memberId, image);
        String previous = members.findById(memberId).orElseThrow().getProfileImgURL();

        String replacement = new TransactionTemplate(transactionManager).execute(status -> {
            profileImageService.upload(memberId, image);
            String path = members.findById(memberId).orElseThrow().getProfileImgURL();
            assertNotEquals(previous, path);
            org.mockito.Mockito.verify(fileStorage, org.mockito.Mockito.never()).delete(previous);
            return path;
        });

        assertEquals(replacement, members.findById(memberId).orElseThrow().getProfileImgURL());
        org.mockito.Mockito.verify(fileStorage).delete(previous);
        org.mockito.Mockito.verify(fileStorage, org.mockito.Mockito.never()).delete(replacement);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            profileImageService.delete(memberId);
            profileImageService.delete(memberId);
            org.mockito.Mockito.verify(fileStorage, org.mockito.Mockito.never()).delete(replacement);
        });
        assertNull(members.findById(memberId).orElseThrow().getProfileImgURL());
        org.mockito.Mockito.verify(fileStorage).delete(replacement);
    }

    @Test
    void profileReplacementRollbackRestoresDatabaseAddressAndDeletesOnlyNewFile() throws IOException {
        long memberId = seedFundedMember(12_000_000L);
        MockMultipartFile image = pngUpload();
        profileImageService.upload(memberId, image);
        String previous = members.findById(memberId).orElseThrow().getProfileImgURL();
        AtomicReference<String> replacement = new AtomicReference<>();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            profileImageService.upload(memberId, image);
            replacement.set(members.findById(memberId).orElseThrow().getProfileImgURL());
            assertNotEquals(previous, replacement.get());
            org.mockito.Mockito.verify(fileStorage, org.mockito.Mockito.never()).delete(previous);
            org.mockito.Mockito.verify(fileStorage, org.mockito.Mockito.never()).delete(replacement.get());
            status.setRollbackOnly();
        });

        assertEquals(previous, members.findById(memberId).orElseThrow().getProfileImgURL());
        org.mockito.Mockito.verify(fileStorage, org.mockito.Mockito.never()).delete(previous);
        org.mockito.Mockito.verify(fileStorage).delete(replacement.get());
    }

    private MockMultipartFile pngUpload() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), "png", bytes);
        return new MockMultipartFile("file", "profile.png", "image/png", bytes.toByteArray());
    }

    @Test
    void withdrawalCancelsRealBuyOrderReleasesReservationAndTransfersCashToSink() {
        long memberId = seedFundedMember(12_000_000L);
        OrderResponse order = placeRestingBuy(memberId);
        assertTrue(wallets.findById(memberId).orElseThrow().getLockedBalance() > 0L);

        authService.withdraw(memberId);

        Wallet wallet = wallets.findById(memberId).orElseThrow();
        assertEquals(0L, wallet.getBalance());
        assertEquals(0L, wallet.getLockedBalance());
        assertEquals(OrderStatus.CANCELLED, orders.findById(order.orderId()).orElseThrow().getStatus());
        assertEquals(NOW, members.findById(memberId).orElseThrow().getWithdrawnAt());
        assertCashGroup(TransactionReason.ACCOUNT_WITHDRAWAL, memberId, -12_000_000L,
                AccountType.WITHDRAWAL_SINK, 12_000_000L);
    }

    @Test
    void failureAfterWithdrawalLedgerRestoresOrderReservationsCashAndMember() {
        long memberId = seedFundedMember(12_000_000L);
        OrderResponse order = placeRestingBuy(memberId);
        Wallet before = wallets.findById(memberId).orElseThrow();
        long availableBefore = before.getBalance();
        long lockedBefore = before.getLockedBalance();
        ledger.failAfterRecord(TransactionReason.ACCOUNT_WITHDRAWAL);

        assertThrows(InjectedLedgerFailure.class, () -> authService.withdraw(memberId));

        assertEquals(2, ledger.rowsObservedBeforeFault());
        Wallet after = wallets.findById(memberId).orElseThrow();
        assertEquals(availableBefore, after.getBalance());
        assertEquals(lockedBefore, after.getLockedBalance());
        assertEquals(OrderStatus.NEW, orders.findById(order.orderId()).orElseThrow().getStatus());
        Member member = members.findById(memberId).orElseThrow();
        assertNull(member.getWithdrawnAt());
        assertEquals(EMAIL, member.getEmail());
        assertEquals("funds", member.getNickname());
        assertTrue(passwordEncoder.matches(PASSWORD, member.getPasswordHash()));
        assertEquals(0, rowsFor(TransactionReason.ACCOUNT_WITHDRAWAL));
        assertEquals(2, rowsFor(TransactionReason.SEED));
    }

    @Test
    void bonusLedgerFailureRestoresWalletAndLeavesNoPaymentRecord() {
        long memberId = seedFundedMember(12_000_000L);
        ledger.failAfterRecord(TransactionReason.DAILY_BONUS);

        assertThrows(InjectedLedgerFailure.class, () -> walletService.claimDailyBonus(memberId));

        assertEquals(2, ledger.rowsObservedBeforeFault());
        assertEquals(12_000_000L, wallets.findById(memberId).orElseThrow().getBalance());
        assertEquals(0, rowsFor(TransactionReason.DAILY_BONUS));
        assertEquals(2, rowsFor(TransactionReason.SEED));
    }

    @Test
    void simultaneousBonusRequestsCommitExactlyOnePayment() throws Exception {
        long memberId = seedFundedMember(12_000_000L);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> claimBonusTogether(memberId, ready, start));
            var second = executor.submit(() -> claimBonusTogether(memberId, ready, start));
            assertTrue(ready.await(10, TimeUnit.SECONDS), "both requests must be ready");
            start.countDown();
            List<Boolean> outcomes = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
            assertEquals(1L, outcomes.stream().filter(Boolean::booleanValue).count());
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }

        assertEquals(20_000_000L, wallets.findById(memberId).orElseThrow().getBalance());
        assertCashGroup(TransactionReason.DAILY_BONUS, memberId, 8_000_000L,
                AccountType.BONUS_POOL, -8_000_000L);
    }

    @Test
    void duplicateBonusRemainsBlockedAfterAssetsFallUntilTheNextUtcDay() {
        long memberId = seedFundedMember(12_000_000L);
        walletService.claimDailyBonus(memberId);
        assertEquals(20_000_000L, wallets.findById(memberId).orElseThrow().getBalance());
        assertCashGroup(TransactionReason.DAILY_BONUS, memberId, 8_000_000L,
                AccountType.BONUS_POOL, -8_000_000L);

        // 자산 기준선 때문이 아니라 지급 이력 때문에 거절되는지 실제 변경을 커밋해 확인한다.
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                wallets.findWithLockByMemberId(memberId).orElseThrow().withdraw(8_000_000L));
        assertEquals(12_000_000L, wallets.findById(memberId).orElseThrow().getBalance());

        for (Instant retryAt : List.of(NOW.plusSeconds(1),
                Instant.parse("2026-10-01T15:00:00Z"), // KST는 다음 날짜지만 UTC는 같은 날짜다.
                Instant.parse("2026-10-01T23:59:59Z"))) {
            clock.moveTo(retryAt);
            BusinessException failure = assertThrows(BusinessException.class,
                    () -> walletService.claimDailyBonus(memberId));
            assertEquals(ErrorCode.BONUS_NOT_ELIGIBLE, failure.getErrorCode());
            Wallet unchanged = wallets.findById(memberId).orElseThrow();
            assertEquals(12_000_000L, unchanged.getBalance());
            assertEquals(0L, unchanged.getLockedBalance());
            assertEquals(2, rowsFor(TransactionReason.DAILY_BONUS));
        }

        Instant nextUtcDay = Instant.parse("2026-10-02T00:00:00Z");
        clock.moveTo(nextUtcDay);
        walletService.claimDailyBonus(memberId);
        assertEquals(20_000_000L, wallets.findById(memberId).orElseThrow().getBalance());
        assertEquals(0L, wallets.findById(memberId).orElseThrow().getLockedBalance());
        assertEquals(4, rowsFor(TransactionReason.DAILY_BONUS));
        var groups = jdbc.queryForList("""
                SELECT group_id, COUNT(*) AS line_count, SUM(cash_delta) AS cash_sum,
                       SUM(share_delta) AS share_sum,
                       SUM(CASE WHEN account_type = 'USER' AND member_id = ?
                                THEN cash_delta ELSE 0 END) AS user_cash,
                       SUM(CASE WHEN account_type = 'BONUS_POOL' AND member_id IS NULL
                                THEN cash_delta ELSE 0 END) AS pool_cash
                FROM account_transaction WHERE reason = 'DAILY_BONUS' GROUP BY group_id
                """, memberId);
        assertEquals(2, groups.size());
        for (var group : groups) {
            assertEquals(2L, ((Number) group.get("line_count")).longValue());
            assertEquals(0L, ((Number) group.get("cash_sum")).longValue());
            assertEquals(0L, ((Number) group.get("share_sum")).longValue());
            assertEquals(8_000_000L, ((Number) group.get("user_cash")).longValue());
            assertEquals(-8_000_000L, ((Number) group.get("pool_cash")).longValue());
        }
        assertEquals(List.of(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC),
                LocalDateTime.ofInstant(nextUtcDay, ZoneOffset.UTC)), jdbc.query("""
                SELECT created_at FROM account_transaction
                WHERE reason = 'DAILY_BONUS' AND account_type = 'USER' ORDER BY id
                """, (resultSet, row) -> resultSet.getTimestamp("created_at").toLocalDateTime()));
        String dayRows = """
                SELECT COUNT(*) FROM account_transaction WHERE reason = 'DAILY_BONUS'
                AND created_at >= ? AND created_at < ?
                """;
        assertEquals(2, jdbc.queryForObject(dayRows, Integer.class,
                Timestamp.valueOf(LocalDateTime.ofInstant(
                        Instant.parse("2026-10-01T00:00:00Z"), ZoneOffset.UTC)),
                Timestamp.valueOf(LocalDateTime.ofInstant(nextUtcDay, ZoneOffset.UTC))));
        assertEquals(2, jdbc.queryForObject(dayRows, Integer.class,
                Timestamp.valueOf(LocalDateTime.ofInstant(nextUtcDay, ZoneOffset.UTC)),
                Timestamp.valueOf(LocalDateTime.ofInstant(
                        Instant.parse("2026-10-03T00:00:00Z"), ZoneOffset.UTC))));
        assertEquals(2, rowsFor(TransactionReason.SEED));
    }

    @Test
    void reservedCashAndSharesRemainPartOfBonusEligibility() {
        long memberId = seedFundedMember(12_000_000L);
        placeRestingBuy(memberId);
        jdbc.update("""
                INSERT INTO holding (member_id, player_id, quantity, locked_quantity, total_cost, version)
                VALUES (?, ?, 0, 8, 8000000, 0)
                """, memberId, PLAYER_ID);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> walletService.claimDailyBonus(memberId));

        assertEquals(ErrorCode.BONUS_NOT_ELIGIBLE, exception.getErrorCode());
        Wallet wallet = wallets.findById(memberId).orElseThrow();
        assertEquals(12_000_000L, wallet.getBalance() + wallet.getLockedBalance());
        assertEquals(0, rowsFor(TransactionReason.DAILY_BONUS));
    }

    private boolean claimBonusTogether(long memberId, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("concurrent bonus start timed out");
        }
        try {
            walletService.claimDailyBonus(memberId);
            return true;
        } catch (BusinessException exception) {
            assertEquals(ErrorCode.BONUS_NOT_ELIGIBLE, exception.getErrorCode());
            return false;
        }
    }

    private long seedFundedMember(long cashUnit) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            Member member = members.saveAndFlush(new Member(EMAIL, passwordEncoder.encode(PASSWORD),
                    "funds", Role.USER, NOW));
            Wallet wallet = Wallet.createEmpty(member.getId());
            wallet.deposit(cashUnit);
            wallets.save(wallet);
            ledger.record(null, List.of(
                    new EntryLine(TransactionReason.SEED, AccountType.BONUS_POOL, null, null, -cashUnit, 0L),
                    new EntryLine(TransactionReason.SEED, AccountType.USER, member, null, cashUnit, 0L)));
            return member.getId();
        });
    }

    private OrderResponse placeRestingBuy(long memberId) {
        jdbc.update("""
                INSERT INTO player (id, name, team, position, market_value_eur_k, listing_price,
                    total_shares, es0_baseline_milli, dividend_unit, bot_intensity, status, listed_at)
                VALUES (?, 'Funds player', 'Funds team', 'FW', 10000, 1000,
                    10000, 10000, 1000, 'HIGH', 'LISTED', ?)
                """, PLAYER_ID, Timestamp.from(NOW));
        return orderService.placeOrder(memberId, new OrderRequest(PLAYER_ID, OrderSide.BUY, 1_000L, 2L));
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private int rowsFor(TransactionReason reason) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM account_transaction WHERE reason = ?",
                Integer.class, reason.name());
    }

    private void assertCashGroup(TransactionReason reason, long memberId, long memberDelta,
                                 AccountType counterAccount, long counterDelta) {
        var lines = jdbc.queryForList("""
                SELECT group_id, account_type, member_id, player_id, cash_delta, share_delta, ref_id, created_at
                FROM account_transaction WHERE reason = ? ORDER BY id
                """, reason.name());
        assertEquals(2, lines.size());
        assertEquals(lines.getFirst().get("group_id"), lines.getLast().get("group_id"));
        assertEquals(0L, lines.stream().mapToLong(line -> ((Number) line.get("cash_delta")).longValue()).sum());
        assertTrue(lines.stream().allMatch(line -> line.get("player_id") == null
                && ((Number) line.get("share_delta")).longValue() == 0L));
        var user = lines.stream().filter(line -> "USER".equals(line.get("account_type"))).findFirst().orElseThrow();
        assertEquals(memberId, ((Number) user.get("member_id")).longValue());
        assertEquals(memberDelta, ((Number) user.get("cash_delta")).longValue());
        var counter = lines.stream().filter(line -> counterAccount.name().equals(line.get("account_type")))
                .findFirst().orElseThrow();
        assertNull(counter.get("member_id"));
        assertEquals(counterDelta, ((Number) counter.get("cash_delta")).longValue());
    }

    static class InjectedLedgerFailure extends RuntimeException {
        InjectedLedgerFailure() {
            super("injected failure after real ledger rows were flushed");
        }
    }

    /** 정상 경로는 실제 원장 구현을 그대로 호출하고, 지정 사건의 저장·flush 뒤에만 실패시킨다. */
    static class FaultAfterRecordLedger extends AccountTransactionService {
        private final AccountTransactionRepository repository;
        private final JdbcTemplate jdbc;
        private final AtomicReference<TransactionReason> failureReason = new AtomicReference<>();
        private final AtomicInteger rowsBeforeFault = new AtomicInteger();

        FaultAfterRecordLedger(AccountTransactionRepository repository, Clock clock, JdbcTemplate jdbc) {
            super(repository, clock);
            this.repository = repository;
            this.jdbc = jdbc;
        }

        public void failAfterRecord(TransactionReason reason) {
            failureReason.set(reason);
        }

        public void clearFault() {
            failureReason.set(null);
            rowsBeforeFault.set(0);
        }

        public int rowsObservedBeforeFault() {
            return rowsBeforeFault.get();
        }

        @Override
        @Transactional
        public String record(Long refId, List<EntryLine> lines) {
            String groupId = super.record(refId, lines);
            TransactionReason reason = lines.getFirst().reason();
            if (failureReason.compareAndSet(reason, null)) {
                repository.flush();
                rowsBeforeFault.set(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM account_transaction WHERE group_id = ?", Integer.class, groupId));
                throw new InjectedLedgerFailure();
            }
            return groupId;
        }
    }

    static final class MutableClock extends Clock {
        private volatile Instant now = NOW;

        void moveTo(Instant instant) {
            now = instant;
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FundsTestConfig {
        @Bean MutableClock clock() { return new MutableClock(); }

        @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

        @Bean JwtTokenProvider jwtTokenProvider(Clock clock) {
            String secret = Base64.getEncoder().encodeToString(new byte[32]);
            return new JwtTokenProvider(secret, 3600L, 1209600L, clock);
        }

        @Bean FileStorage fileStorage() { return org.mockito.Mockito.mock(FileStorage.class); }

        @Bean FaultAfterRecordLedger accountTransactionService(
                AccountTransactionRepository repository, Clock clock, JdbcTemplate jdbc) {
            return new FaultAfterRecordLedger(repository, clock, jdbc);
        }

        @Bean static BeanFactoryPostProcessor disableScheduledTicks() {
            return beanFactory -> {
                String name = org.springframework.scheduling.config.TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME;
                if (beanFactory instanceof BeanDefinitionRegistry registry && registry.containsBeanDefinition(name)) {
                    registry.removeBeanDefinition(name);
                }
            };
        }
    }
}
