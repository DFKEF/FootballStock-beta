package com.dfkef.footballstock.player.service;

import static com.dfkef.footballstock.player.domain.CompetitionType.DOMESTIC_CUP_PRIMARY;
import static com.dfkef.footballstock.player.domain.CompetitionType.DOMESTIC_LEAGUE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.player.domain.Competition;
import com.dfkef.footballstock.player.domain.CompetitionClassification;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync.CatalogEntry;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class CompetitionCatalogSyncTest {

    private CompetitionRepository competitionRepository;
    private CompetitionClassificationRepository classificationRepository;
    private LeagueStrengthSnapshotRepository strengthSnapshotRepository;
    private CompetitionCatalogSync catalogSync;

    @BeforeEach
    void setUp() {
        competitionRepository = mock(CompetitionRepository.class);
        classificationRepository = mock(CompetitionClassificationRepository.class);
        strengthSnapshotRepository = mock(LeagueStrengthSnapshotRepository.class);
        catalogSync = new CompetitionCatalogSync(
                competitionRepository,
                classificationRepository,
                strengthSnapshotRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void synchronizesOnlyOwnedTypesAndKeepsSnapshotReferences() {
        Competition existing = competition(2L, "Old country", "Old name", false, false);
        Competition deleted = competition(3L, "Spain", "Deleted", true, true);
        CompetitionClassification existingClassification = classification(2L, DOMESTIC_CUP_PRIMARY);
        CompetitionClassification deletedClassification = classification(3L, DOMESTIC_LEAGUE);
        CompetitionClassification keptClassification = classification(4L, DOMESTIC_LEAGUE);
        CompetitionClassification cupClassification = classification(5L, DOMESTIC_CUP_PRIMARY);
        when(classificationRepository.findAll()).thenReturn(List.of(
                existingClassification,
                deletedClassification,
                keptClassification,
                cupClassification));
        when(strengthSnapshotRepository.existsByLeagueId(3L)).thenReturn(false);
        when(strengthSnapshotRepository.existsByLeagueId(4L)).thenReturn(true);
        when(competitionRepository.findAllById(List.of(3L))).thenReturn(List.of(deleted));
        when(competitionRepository.findAllById(Set.of(1L, 2L))).thenReturn(List.of(existing));

        var result = catalogSync.sync(Set.of(DOMESTIC_LEAGUE), List.of(
                new CatalogEntry(1L, "England", "New league", true, true, DOMESTIC_LEAGUE),
                new CatalogEntry(2L, "Germany", "Updated league", true, false, DOMESTIC_LEAGUE)));

        assertEquals(1, result.added());
        assertEquals(1, result.updated());
        assertEquals(1, result.deleted());
        assertEquals(List.of(4L), result.keptLeagueIds());
        assertEquals("Germany", existing.getCountryName());
        assertEquals("Updated league", existing.getName());
        assertEquals(true, existing.isListingSupported());
        assertEquals(false, existing.isFixtureSupported());
        assertEquals(DOMESTIC_LEAGUE, existingClassification.getCompetitionType());
        verify(classificationRepository).deleteAll(List.of(deletedClassification));
        verify(competitionRepository).deleteAll(List.of(deleted));

        ArgumentCaptor<List<Competition>> competitionCaptor = ArgumentCaptor.forClass(List.class);
        verify(competitionRepository).saveAll(competitionCaptor.capture());
        assertEquals(Set.of(1L, 2L), competitionCaptor.getValue().stream()
                .map(Competition::getApiFootballLeagueId)
                .collect(java.util.stream.Collectors.toSet()));
        verify(classificationRepository).saveAll(anyList());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void reuploadChangesOnlyTheClassificationWhenCatalogValuesAreUnchanged(boolean changeType) {
        Competition existing = competition(39L, "England", "Premier League", true, true);
        CompetitionClassification classification = classification(39L,
                changeType ? DOMESTIC_CUP_PRIMARY : DOMESTIC_LEAGUE);
        when(classificationRepository.findAll()).thenReturn(List.of(classification));
        when(competitionRepository.findAllById(Set.of(39L))).thenReturn(List.of(existing));
        var result = catalogSync.sync(Set.of(DOMESTIC_LEAGUE), List.of(
                new CatalogEntry(39L, "England", "Premier League", true, true, DOMESTIC_LEAGUE)));
        assertEquals(0, result.added());
        assertEquals(changeType ? 1 : 0, result.updated());
        assertEquals(0, result.deleted());
        assertEquals(DOMESTIC_LEAGUE, classification.getCompetitionType());
        verify(competitionRepository).saveAll(List.of());
        verify(classificationRepository).saveAll(changeType ? List.of(classification) : List.of());
    }

    private Competition competition(
            long leagueId,
            String countryName,
            String name,
            boolean listingSupported,
            boolean fixtureSupported
    ) {
        return Competition.builder()
                .apiFootballLeagueId(leagueId)
                .countryName(countryName)
                .name(name)
                .listingSupported(listingSupported)
                .fixtureSupported(fixtureSupported)
                .build();
    }

    private CompetitionClassification classification(
            long leagueId,
            com.dfkef.footballstock.player.domain.CompetitionType type
    ) {
        return CompetitionClassification.builder()
                .apiFootballLeagueId(leagueId)
                .competitionType(type)
                .build();
    }
}
