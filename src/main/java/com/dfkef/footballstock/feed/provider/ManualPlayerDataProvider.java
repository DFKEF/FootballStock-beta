package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.player.provider.ListingDataProvider;
import com.dfkef.footballstock.player.provider.PlayerSeasonStatsProvider;
import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.PlayerListingInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 관리자 입력을 기존 상장 Provider 계약으로 제공한다.
 *
 * <p>수동 상장 요청마다 새로 생성하며, 입력 Map은 변경할 수 없는 복사본으로 보관한다.</p>
 */
@Slf4j
@Component
public class ManualPlayerDataProvider implements PlayerSeasonStatsProvider, ListingDataProvider {

    private Map<Long, PlayerListingInfo> playerInfoMap = new ConcurrentHashMap<>();
    private Map<Long, Map<Integer, List<SeasonCompetitionStats>>> seasonStatsMap = new ConcurrentHashMap<>();
    private Map<Long, TeamInfo> teamMap = new ConcurrentHashMap<>();
    private Map<Long, List<TransferRecord>> transferMap = new ConcurrentHashMap<>();
    private Map<Long, Map<Integer, List<TeamSeasonFixture>>> teamSeasonFixtureMap  = new ConcurrentHashMap<>();
    private Map<Integer, List<CompetitionCalendar>> seasonCalendarMap = new ConcurrentHashMap<>();

    @Override
    public PlayerListingInfo fetchPlayerListingInfo(long externalPlayerId) {
        return required(playerInfoMap, externalPlayerId, "player listing info");
    }

    @Override
    public TeamInfo fetchTeam(long apiFootballTeamId) {
        return required(teamMap, apiFootballTeamId, "team info");
    }

    @Override
    public List<TransferRecord> fetchTransfers(long apiFootballPlayerId) {
        return required(transferMap, apiFootballPlayerId, "transfer records");
    }

    @Override
    public List<TeamSeasonFixture> fetchTeamSeasonFixtures(long apiFootballTeamId, int seasonYear) {
        Map<Integer, List<TeamSeasonFixture>> fixtureMap = required(
                teamSeasonFixtureMap, apiFootballTeamId, "team season fixtures");
        return required(fixtureMap, seasonYear, "team season fixtures");
    }

    @Override
    public List<CompetitionCalendar> fetchSeasonCalendar(int seasonYear) {
        return required(seasonCalendarMap, seasonYear, "season calendar");
    }

    @Override
    public String providerKey() {
        return "MANUAL";
    }

    @Override
    public List<Integer> fetchSeasons(long externalPlayerId) {
        return required(seasonStatsMap, externalPlayerId, "season stats")
                .keySet().stream()
                .sorted()
                .toList();
    }

    @Override
    public List<SeasonCompetitionStats> fetchSeasonStats(long externalPlayerId, int season) {
        Map<Integer, List<SeasonCompetitionStats>> statsMap = required(
                seasonStatsMap, externalPlayerId, "season stats");
        return required(statsMap, season, "season stats");
    }

    /*
        고유 메서드
     */

    public void setData(
            Map<Long, PlayerListingInfo> playerInfoMap,
            Map<Long, Map<Integer, List<SeasonCompetitionStats>>> seasonStatsMap,
            Map<Long, TeamInfo> teamMap,
            Map<Long, List<TransferRecord>> transferMap,
            Map<Long, Map<Integer, List<TeamSeasonFixture>>> teamSeasonFixtureMap,
            Map<Integer, List<CompetitionCalendar>> seasonCalendarMap
    ) {
        this.playerInfoMap = playerInfoMap;
        this.seasonStatsMap = copyNestedMap(seasonStatsMap);
        this.teamMap = teamMap;
        this.transferMap = transferMap;
        this.teamSeasonFixtureMap = copyNestedMap(teamSeasonFixtureMap);
        this.seasonCalendarMap = copyListMap(seasonCalendarMap);
    }

    /*
        PRIVATE
     */

    /** 입력 Map을 중첩 목록까지 변경할 수 없는 복사본으로 만든다. */
    private static <K1, K2, V> Map<K1, Map<K2, List<V>>> copyNestedMap(
            Map<K1, Map<K2, List<V>>> source
    ) {
        return source.entrySet().stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(
                        Map.Entry::getKey,
                        entry -> copyListMap(entry.getValue())
                ));
    }

    /** 입력 Map 안의 목록까지 변경할 수 없는 복사본으로 만든다. */
    private static <K, V> Map<K, List<V>> copyListMap(Map<K, List<V>> source) {
        return source.entrySet().stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(
                        Map.Entry::getKey,
                        entry -> List.copyOf(entry.getValue())
                ));
    }

    /** Provider가 요청한 키에 수동 입력이 없으면 상장 계산을 즉시 중단한다. */
    private static <K, V> V required(Map<K, V> source, K key, String dataName) {
        V value = source.get(key);
        if (value == null) {
            throw new IllegalStateException("manual " + dataName + " not found. key=" + key);
        }
        return value;
    }
}
