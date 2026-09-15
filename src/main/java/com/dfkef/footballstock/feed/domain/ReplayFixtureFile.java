package com.dfkef.footballstock.feed.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 관리자가 업로드한 리플레이 경기 JSON — <b>저장 후 고치지 않는다</b>.
 * <p>
 * 경기 준비({@code ReplayBasedSyncService.prepareFromFixtureFile})와 재생 시작({@code ReplayProvider.start})은
 * 서로 다른 요청에서 같은 파일을 다시 읽는다. 그래서 업로드 요청이 끝난 뒤에도 내용을 남겨 둔다.
 * 준비 때 읽은 odds·명단과 재생 때 읽는 이벤트가 같은 내용에서 나와야 같은 파일이 같은 재생이 된다 (D31).
 * <p>
 * {@code content}는 MySQL {@code JSON} 컬럼이라 공백과 객체 키 순서는 보관하지 않는다.
 * 배열 순서는 그대로 남으므로 {@code events}에 적힌 발사 순서도 유지된다.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "replay_fixture_file")
public class ReplayFixtureFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 준비·재생이 파일을 찾는 이름 — JSON의 경기 번호로 정한 {@code {externalFixtureId}.json}이다. */
    @Column(name = "file_name", nullable = false, unique = true)
    private String fileName;

    /** 업로드한 리플레이 경기 JSON. */
    @Column(nullable = false, columnDefinition = "json")
    private String content;

    /** 업로드를 보관한 시각. */
    @Column(name = "uploaded_at", nullable = false)
    private Instant uploadedAt;

    @Builder
    private ReplayFixtureFile(String fileName, String content, Instant uploadedAt) {
        this.fileName = fileName;
        this.content = content;
        this.uploadedAt = uploadedAt;
    }
}
