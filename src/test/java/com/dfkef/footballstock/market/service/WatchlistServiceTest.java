package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.market.dto.WatchlistFolderResponse;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@DataJpaTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({WatchlistService.class, WatchlistServiceTest.TestClockConfig.class})
class WatchlistServiceTest {

    private static final long MEMBER_ID = 1L;
    private static final long OTHER_MEMBER_ID = 2L;
    private static final long PLAYER_ID = 10L;
    private static final long FIRST_FOLDER_ID = 100L;
    private static final long SECOND_FOLDER_ID = 101L;
    private static final Instant NOW = Instant.parse("2026-08-24T00:00:00Z");
    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private WatchlistService service;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void setUp() {
        insertMember(MEMBER_ID, "member");
        insertMember(OTHER_MEMBER_ID, "other-member");
        insertPlayer();
        insertFolder(FIRST_FOLDER_ID, MEMBER_ID, "기본", 0);
        insertFolder(SECOND_FOLDER_ID, MEMBER_ID, "유망주", 1);
    }

    @Test
    @DisplayName("같은 선수도 회원이 소유한 서로 다른 관심 폴더에는 각각 추가할 수 있다")
    void addsSamePlayerToDifferentOwnedFolders() {
        // given — 같은 회원이 소유한 폴더 두 개가 있다.
        // when — 같은 선수를 두 폴더에 각각 추가한다.
        service.addPlayer(MEMBER_ID, FIRST_FOLDER_ID, PLAYER_ID);
        service.addPlayer(MEMBER_ID, SECOND_FOLDER_ID, PLAYER_ID);
        entityManager.flush();

        // then — 두 항목 모두 주입된 Clock 시각으로 저장된다.
        assertEquals(2, countItems(PLAYER_ID));
        assertEquals(NOW, createdAt(FIRST_FOLDER_ID, PLAYER_ID));
        assertEquals(NOW, createdAt(SECOND_FOLDER_ID, PLAYER_ID));
    }

    @Test
    @DisplayName("내 관심 폴더만 sortOrder 순서의 DTO 목록으로 반환한다")
    void returnsOnlyOwnedFoldersInSortOrder() {
        // given — 다른 회원의 폴더도 함께 저장한다.
        insertFolder(200L, OTHER_MEMBER_ID, "다른 회원 폴더", -1);

        // when — 내 관심 폴더를 조회한다.
        List<WatchlistFolderResponse> folderList = service.getFolders(MEMBER_ID);

        // then — 내 폴더만 정렬된 DTO로 반환한다.
        assertEquals(2, folderList.size());
        assertEquals("기본", folderList.get(0).name());
        assertEquals(0, folderList.get(0).sortOrder());
        assertEquals("유망주", folderList.get(1).name());
        assertEquals(1, folderList.get(1).sortOrder());
    }

    @Test
    @DisplayName("다른 회원의 관심 폴더에는 선수를 추가할 수 없다")
    void rejectsAddingPlayerToAnotherMembersFolder() {
        // given — 요청 회원과 폴더 소유자가 다르다.
        // when — 다른 회원의 폴더를 변경하려 한다.
        assertThrows(
                BusinessException.class,
                () -> service.addPlayer(OTHER_MEMBER_ID, FIRST_FOLDER_ID, PLAYER_ID)
        );

        // then — 비즈니스 예외가 발생하고 항목은 저장되지 않는다.
        assertEquals(0, countItems(PLAYER_ID));
    }

    @Test
    @DisplayName("관심 종목 삭제는 지정한 폴더의 항목만 지운다")
    void removesOnlyTheItemInTheRequestedFolder() {
        // given — 같은 선수가 두 폴더에 들어 있다.
        insertItem(FIRST_FOLDER_ID, PLAYER_ID);
        insertItem(SECOND_FOLDER_ID, PLAYER_ID);
        // when — 첫 번째 폴더에서만 선수를 제거한다.
        service.removePlayer(MEMBER_ID, FIRST_FOLDER_ID, PLAYER_ID);
        entityManager.flush();

        // then — 두 번째 폴더의 항목은 그대로 남는다.
        assertEquals(0, countItems(FIRST_FOLDER_ID, PLAYER_ID));
        assertEquals(1, countItems(SECOND_FOLDER_ID, PLAYER_ID));
    }

    @Test
    @DisplayName("새 관심 폴더는 회원의 마지막 표시 순서에 추가한다")
    void createsFolderAtTheEndOfOwnedFolders() {
        service.createFolder(MEMBER_ID, "수비수");

        assertEquals(3, countOwnedFolders(MEMBER_ID));
        assertEquals("수비수", folderName(MEMBER_ID, 2));
    }

    @Test
    @DisplayName("소유한 관심 폴더의 이름을 변경한다")
    void renamesOwnedFolder() {
        service.updateFolder(MEMBER_ID, FIRST_FOLDER_ID, "주전", null);
        entityManager.flush();

        assertEquals("주전", folderName(FIRST_FOLDER_ID));
    }

    @Test
    @DisplayName("다른 회원의 관심 폴더 이름은 변경할 수 없다")
    void rejectsRenamingAnotherMembersFolder() {
        assertThrows(
                BusinessException.class,
                () -> service.updateFolder(OTHER_MEMBER_ID, FIRST_FOLDER_ID, "침범", null)
        );

        assertEquals("기본", folderName(FIRST_FOLDER_ID));
    }

    @Test
    @DisplayName("폴더 표시 순서를 변경하면 조회 결과에도 새 순서가 반영된다")
    void changesFolderSortOrder() {
        service.updateFolder(MEMBER_ID, FIRST_FOLDER_ID, null, 2);

        List<WatchlistFolderResponse> folderList = service.getFolders(MEMBER_ID);
        assertEquals(SECOND_FOLDER_ID, folderList.getFirst().id());
        assertEquals(FIRST_FOLDER_ID, folderList.get(1).id());
        assertEquals(2, folderList.get(1).sortOrder());
    }

    @Test
    @DisplayName("관심 폴더를 삭제하면 폴더 항목도 함께 삭제한다")
    void deletesFolderAndItsItems() {
        insertItem(FIRST_FOLDER_ID, PLAYER_ID);
        service.deleteFolder(MEMBER_ID, FIRST_FOLDER_ID);
        entityManager.flush();

        assertEquals(0, countFolder(FIRST_FOLDER_ID));
        assertEquals(0, countItems(FIRST_FOLDER_ID, PLAYER_ID));
        assertEquals(1, countFolder(SECOND_FOLDER_ID));
    }

    private int countItems(long playerId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM watchlist_folder_item WHERE player_id = ?",
                Integer.class,
                playerId
        );
    }

    private int countOwnedFolders(long memberId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM watchlist_folder WHERE member_id = ?",
                Integer.class,
                memberId
        );
    }

    private int countFolder(long folderId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM watchlist_folder WHERE id = ?",
                Integer.class,
                folderId
        );
    }

    private String folderName(long folderId) {
        return jdbcTemplate.queryForObject(
                "SELECT name FROM watchlist_folder WHERE id = ?",
                String.class,
                folderId
        );
    }

    private String folderName(long memberId, int sortOrder) {
        return jdbcTemplate.queryForObject(
                """
                SELECT name FROM watchlist_folder
                WHERE member_id = ? AND sort_order = ?
                """,
                String.class,
                memberId,
                sortOrder
        );
    }

    private int countItems(long folderId, long playerId) {
        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) FROM watchlist_folder_item
                WHERE folder_id = ? AND player_id = ?
                """,
                Integer.class,
                folderId,
                playerId
        );
    }

    private Instant createdAt(long folderId, long playerId) {
        LocalDateTime createdAt = jdbcTemplate.queryForObject(
                """
                SELECT created_at FROM watchlist_folder_item
                WHERE folder_id = ? AND player_id = ?
                """,
                LocalDateTime.class,
                folderId,
                playerId
        );
        return createdAt.toInstant(ZoneOffset.UTC);
    }

    private void insertMember(long memberId, String name) {
        jdbcTemplate.update(
                """
                INSERT INTO member
                    (id, email, password_hash, nickname, role, created_at)
                VALUES (?, ?, 'hash', ?, 'USER', ?)
                """,
                memberId,
                name + "@test.local",
                name,
                utcTimestamp(NOW)
        );
    }

    private void insertPlayer() {
        jdbcTemplate.update(
                """
                INSERT INTO player
                    (id, name, team, position, market_value_eur_k, listing_price,
                     total_shares, es0_baseline_milli, dividend_unit,
                     bot_intensity, status, listed_at)
                VALUES (?, 'player', 'team', 'FW', 100000, 1000,
                        10000, 1000, 10, 'HIGH', 'LISTED', ?)
                """,
                PLAYER_ID,
                utcTimestamp(NOW)
        );
    }

    private void insertFolder(long folderId, long memberId, String name, int sortOrder) {
        jdbcTemplate.update(
                """
                INSERT INTO watchlist_folder (id, member_id, name, sort_order)
                VALUES (?, ?, ?, ?)
                """,
                folderId,
                memberId,
                name,
                sortOrder
        );
    }

    private void insertItem(long folderId, long playerId) {
        jdbcTemplate.update(
                """
                INSERT INTO watchlist_folder_item (folder_id, player_id, created_at)
                VALUES (?, ?, ?)
                """,
                folderId,
                playerId,
                utcTimestamp(NOW)
        );
    }

    private Timestamp utcTimestamp(Instant instant) {
        return Timestamp.valueOf(LocalDateTime.ofInstant(instant, ZoneOffset.UTC));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfig {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
