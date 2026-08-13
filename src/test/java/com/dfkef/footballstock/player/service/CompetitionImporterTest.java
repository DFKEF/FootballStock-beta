package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.dfkef.footballstock.player.domain.Competition;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class CompetitionImporterTest {

    private MockRestServiceServer server;
    private CompetitionRepository competitionRepository;
    private CompetitionImporter competitionImporter;

    @BeforeEach
    void setUp() {
        RestClient.Builder restClientBuilder = RestClient.builder();
        server = MockRestServiceServer.bindTo(restClientBuilder).build();
        competitionRepository = mock(CompetitionRepository.class);
        competitionImporter = new CompetitionImporter(
                restClientBuilder.build(), competitionRepository);
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    @Test
    @DisplayName("API-Football 대회 카탈로그를 엔티티로 매핑해 한 번에 저장한다")
    @SuppressWarnings("unchecked")
    void importsCompetitionCatalog() {
        server.expect(requestTo("/leagues"))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        {
                          "errors": [],
                          "response": [
                            {
                              "league": {"id": 39, "name": "Premier League"},
                              "country": {"name": "England"}
                            },
                            {
                              "league": {"id": 2, "name": "UEFA Champions League"},
                              "country": {"name": "World"}
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        int importedCount = competitionImporter.importCompetitions();

        ArgumentCaptor<List<Competition>> captor = ArgumentCaptor.forClass(List.class);
        verify(competitionRepository).saveAll(captor.capture());
        List<Competition> saved = captor.getValue();

        assertAll(
                () -> assertEquals(2, importedCount),
                () -> assertEquals(2, saved.size()),
                () -> assertEquals(39L, saved.get(0).getApiFootballLeagueId()),
                () -> assertEquals("England", saved.get(0).getCountryName()),
                () -> assertEquals("Premier League", saved.get(0).getName()),
                () -> assertEquals(2L, saved.get(1).getApiFootballLeagueId()),
                () -> assertEquals("World", saved.get(1).getCountryName()),
                () -> assertEquals("UEFA Champions League", saved.get(1).getName())
        );
    }

    @Test
    @DisplayName("API-Football 오류 envelope를 정상 응답으로 저장하지 않는다")
    void rejectsApiErrorEnvelope() {
        server.expect(requestTo("/leagues"))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        {
                          "errors": {"token": "invalid api key"},
                          "response": []
                        }
                        """, MediaType.APPLICATION_JSON));

        assertThrows(IllegalStateException.class,
                () -> competitionImporter.importCompetitions());
        verifyNoInteractions(competitionRepository);
    }

    @Test
    @DisplayName("필수 ID·국가명·대회명 중 하나라도 없으면 저장하지 않는다")
    void rejectsCompetitionWithMissingRequiredField() {
        server.expect(requestTo("/leagues"))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        {
                          "errors": [],
                          "response": [
                            {
                              "league": {"id": 39, "name": ""},
                              "country": {"name": "England"}
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        assertThrows(IllegalStateException.class,
                () -> competitionImporter.importCompetitions());
        verifyNoInteractions(competitionRepository);
    }
}
