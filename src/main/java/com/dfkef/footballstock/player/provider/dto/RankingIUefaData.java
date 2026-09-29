package com.dfkef.footballstock.player.provider.dto;

import com.dfkef.footballstock.player.provider.RankingIUefaCoefficientProvider;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** rankingiuefa.pl 공개 JSON 응답을 그대로 받는 record 모음. {@code RankingIUefaCoefficientProvider}만 쓴다. */
public final class RankingIUefaData {
    private RankingIUefaData() {
    }

    /**
     * {@code GET /countries/five-years/{baseYear}} 응답 전체.
     *
     * @param baseYear 계수 기준 연도 — 요청 연도와 같아야 한다
     * @param seasonLabel 표시용 시즌 이름
     * @param columns 연도별 열 정보
     * @param rows 협회(국가)별 행
     */
    public record RankingIUefaApiResponse(
            int baseYear,
            String seasonLabel,
            List<SeasonColumn> columns,
            List<CountryRow> rows
    ) {
    }

    /**
     * 응답 표의 연도 열 하나.
     *
     * @param key 열 키
     * @param title 열 제목
     */
    public record SeasonColumn(
            String key,
            String title
    ) {
    }

    /**
     * 협회(국가) 한 행.
     *
     * @param rank 순위
     * @param country 협회 이름
     * @param total 5년 합계 계수(소수)
     * @param years 연도별 계수
     * @param totalParticipants 참가 팀 수
     * @param activeParticipants 아직 대회에 남은 팀 수
     */
    public record CountryRow(
            int rank,
            String country,
            BigDecimal total,
            Map<String, BigDecimal> years,
            Integer totalParticipants,
            Integer activeParticipants
    ) {
    }
}
