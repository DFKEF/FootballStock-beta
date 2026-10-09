package com.dfkef.footballstock.player.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * 관리자 CSV 업로드가 공통으로 사용하는 단순 CSV 표 파서.
 * <p>
 * <b>왜 있나</b> — 리그 CSV와 컵 CSV가 같은 규칙으로 읽히도록 파싱과 값 검증을 한곳에 모았다.
 * <b>쓰는 곳</b> — {@code LeagueCatalogImporter.readLeagueData}, {@code CupCatalogImporter.readEntries}.
 * <p>
 * 규칙: 첫 줄이 헤더이고 헤더 이름이 겹치면 실패한다. 빈 줄은 건너뛰고, 열 개수가 헤더와 다른 줄은 실패한다.
 * 값 변환과 검증은 {@link Row}가 맡으며 실패 메시지에는 항상 파일 경로와 줄 번호가 붙는다.
 */
public final class CsvTable {

    private CsvTable() {
    }

    /**
     * CSV 파일 한 장을 헤더 기준 행 목록으로 읽는다.
     * <p>
     * 헤더 첫 칸의 BOM은 떼고 비교한다. 데이터 줄끼리는 서로 영향이 없어 병렬로 변환하며, 결과는 파일 순서를 유지한다.
     * <b>호출하는 곳</b> — {@code LeagueCatalogImporter}, {@code CupCatalogImporter}.
     *
     * @param path 읽을 CSV 파일 경로
     * @return 헤더 이름으로 값을 꺼낼 수 있는 행 목록
     * @throws IllegalStateException 파일이 비었거나 헤더가 겹치거나 파일을 읽지 못했을 때
     */
    public static List<Row> read(Path path) {
        try {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            if (lines.isEmpty()) {
                throw new IllegalStateException("CSV is empty: " + path);
            }

            List<String> headers = parseLine(lines.getFirst(), path, 1);
            if (!headers.isEmpty()) {
                headers.set(0, headers.getFirst().replace("\uFEFF", ""));
            }
            if (new HashSet<>(headers).size() != headers.size()) {
                throw new IllegalStateException("CSV contains duplicate headers: " + path);
            }

            return IntStream.range(1, lines.size())
                    .parallel()
                    .filter(index -> !lines.get(index).isBlank())
                    .mapToObj(index -> toRow(path, index + 1, headers, lines.get(index)))
                    .toList();
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to read CSV: " + path, exception);
        }
    }

    /** 데이터 줄 하나를 헤더 이름 → 값 Map으로 바꾼다. 열 개수가 헤더와 다르면 줄 번호와 함께 실패시킨다. */
    private static Row toRow(Path path, int lineNumber, List<String> headers, String line) {
        List<String> values = parseLine(line, path, lineNumber);
        if (values.size() != headers.size()) {
            throw new IllegalStateException(
                    "CSV column count mismatch: " + path + ":" + lineNumber);
        }

        Map<String, String> columns = new HashMap<>();
        IntStream.range(0, headers.size())
                .forEach(column -> columns.put(headers.get(column), values.get(column)));
        return new Row(path, lineNumber, columns);
    }

    /** 한 줄을 쉼표로 자른다. 큰따옴표 안의 쉼표는 값으로 두고, 큰따옴표 두 개는 문자 하나로 읽는다. 따옴표가 닫히지 않으면 실패시킨다. */
    private static List<String> parseLine(String line, Path path, int lineNumber) {
        // ponytail: 현재 export처럼 레코드가 한 줄인 CSV만 지원한다. multiline 필드가 생기면 CSV 라이브러리로 교체한다.
        List<String> values = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        boolean quoted = false;

        for (int index = 0; index < line.length(); index++) {
            char current = line.charAt(index);
            if (current == '"') {
                if (quoted && index + 1 < line.length() && line.charAt(index + 1) == '"') {
                    value.append('"');
                    index++;
                } else {
                    quoted = !quoted;
                }
            } else if (current == ',' && !quoted) {
                values.add(value.toString());
                value.setLength(0);
            } else {
                value.append(current);
            }
        }

        if (quoted) {
            throw new IllegalStateException("Unclosed CSV quote: " + path + ":" + lineNumber);
        }
        values.add(value.toString());
        return values;
    }

    /**
     * CSV 한 줄 — 헤더 이름으로 값을 꺼내고, 형식 검증 실패를 파일 경로·줄 번호가 붙은 예외로 만든다.
     *
     * @param path 이 행이 나온 CSV 파일
     * @param lineNumber 1부터 세는 파일 줄 번호
     * @param columns 헤더 이름 → 값
     */
    public record Row(Path path, int lineNumber, Map<String, String> columns) {

        /** 헤더가 있는지 확인하고 앞뒤 공백을 지운 값을 돌려준다. 헤더 자체가 없으면 실패시킨다. */
        private String value(String name) {
            if (!columns.containsKey(name)) {
                throw error("missing CSV header=" + name);
            }
            return columns.get(name).trim();
        }

        /** 비어 있으면 안 되는 문자열 값(국가·대회 이름 등). 공백뿐이면 실패시킨다. */
        public String required(String name) {
            String value = value(name);
            if (value.isBlank()) {
                throw error("blank CSV value=" + name);
            }
            return value;
        }

        /** 양의 정수 값({@code opta_rank}). 숫자가 아니거나 0 이하면 실패시킨다. */
        public int positiveInt(String name) {
            try {
                int value = Integer.parseInt(required(name));
                if (value <= 0) {
                    throw error("CSV value must be positive: " + name + "=" + value);
                }
                return value;
            } catch (NumberFormatException exception) {
                throw error("invalid integer: " + name, exception);
            }
        }

        /** 양의 정수 값({@code api_football_league_id}). 숫자가 아니거나 0 이하면 실패시킨다. */
        public long positiveLong(String name) {
            try {
                long value = Long.parseLong(required(name));
                if (value <= 0) {
                    throw error("CSV value must be positive: " + name + "=" + value);
                }
                return value;
            } catch (NumberFormatException exception) {
                throw error("invalid long: " + name, exception);
            }
        }

        /** {@code TRUE}·{@code FALSE}(대소문자 무시)만 허용하는 참·거짓 값. 그 밖의 값은 실패시킨다. */
        public boolean requiredBoolean(String name) {
            String value = required(name);
            if ("TRUE".equalsIgnoreCase(value)) {
                return true;
            }
            if ("FALSE".equalsIgnoreCase(value)) {
                return false;
            }
            throw error("invalid boolean: " + name + "=" + value);
        }

        /** 소수 값을 × 1,000 정수로 바꾼다(반올림). 예: {@code opta_overall_rating} 89.35 → {@code 89350}. */
        public long milli(String name) {
            String value = required(name);
            try {
                return new BigDecimal(value)
                        .movePointRight(3)
                        .setScale(0, RoundingMode.HALF_UP)
                        .longValueExact();
            } catch (NumberFormatException | ArithmeticException exception) {
                throw error("invalid decimal: " + name + "=" + value, exception);
            }
        }

        /** 파일 경로와 줄 번호를 붙인 예외를 만든다. {@code CupCatalogImporter}가 대회 분류 검증에도 쓴다. */
        public IllegalStateException error(String message) {
            return new IllegalStateException(message + " at " + path + ":" + lineNumber);
        }

        /** 원인 예외를 보존한 채 파일 경로와 줄 번호를 붙인다. */
        private IllegalStateException error(String message, Exception cause) {
            return new IllegalStateException(
                    message + " at " + path + ":" + lineNumber, cause);
        }
    }
}
