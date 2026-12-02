package com.autoerd.application.businessrule;

import com.autoerd.domain.businessrule.model.BusinessRuleType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 지정 양식 Markdown 을 업무 규칙 등록 요청 목록으로 바꾸는 줄 단위 파서 (이슈 #36 설계 1절, 2.3, 2.5).
 *
 * <p>Spring, DB 의존이 없는 순수 함수다. 파서 수준 형식(제목, 키, 필수 키, 예/아니오, 한 줄 길이)만 확인한다.
 * 길이/형식 안전성/값 목록 검증은 기존 {@link BusinessRuleValidator} 가, 테이블/컬럼 존재 검증은 서비스가 맡는다.
 * 파일 크기, 인코딩, 규칙 수 상한도 서비스 계층 책임이라 여기서 다루지 않는다.
 *
 * <p>오류가 하나라도 난 절은 규칙으로 내보내지 않고 오류만 남긴다. 절 하나에는 처음 난 오류 하나만 남긴다
 * (설계 3.4). 예외로, 닫히지 않은 코드 펜스/HTML 주석 오류는 그 절에 이미 오류가 있어도 남긴다.
 * 그 뒤의 내용이 모두 무시되었다는 것을 알려야 하기 때문이다.
 */
public final class BusinessRuleMarkdownParser {

    /** 한 줄 최대 길이 (설계 1.1). 넘으면 그 행을 오류로 표시한다. */
    public static final int MAX_LINE_LENGTH = 4000;

    /** 4000자를 넘는 절 제목을 오류의 heading 으로 돌려줄 때 남기는 앞부분 길이. */
    private static final int MAX_HEADING_ECHO = 100;
    private static final String ELLIPSIS = "...";

    private static final Pattern LINE_BREAK = Pattern.compile("\r\n|\r|\n");
    private static final char BOM = '﻿';
    private static final String FENCE = "```";
    private static final String COMMENT_OPEN = "<!--";
    private static final String COMMENT_CLOSE = "-->";
    private static final String JOIN_ARROW = "->";

    private static final String KEY_TABLE = "테이블";
    private static final String KEY_CONDITION = "조건";
    private static final String KEY_VALUE = "값";
    private static final String KEY_COLUMN = "컬럼";
    private static final String KEY_ALIASES = "별칭";
    private static final String KEY_JOIN = "조인";
    private static final String KEY_AUTO_INCLUDE = "자동 포함";
    private static final String KEY_DESCRIPTION = "설명";
    private static final String KEY_ENABLED = "사용";

    private static final Map<String, BusinessRuleType> TYPE_ALIASES = Map.of(
            "용어", BusinessRuleType.TERM,
            "기본 조건", BusinessRuleType.TABLE_DEFAULT_FILTER,
            "테이블 기본 조건", BusinessRuleType.TABLE_DEFAULT_FILTER,
            "기간 기준", BusinessRuleType.PERIOD_COLUMN,
            "기간 기준 컬럼", BusinessRuleType.PERIOD_COLUMN,
            "함께 쓰는 테이블", BusinessRuleType.JOIN_WITH,
            "값 목록", BusinessRuleType.COLUMN_VALUES,
            "컬럼 값 목록", BusinessRuleType.COLUMN_VALUES);

    /** 유형별 허용 키와 그 키가 채우는 요청 필드 (설계 1.3, 1.4). 값 목록 절의 코드 행은 따로 처리한다. */
    private static final Map<BusinessRuleType, Map<String, String>> KEY_FIELDS = Map.of(
            BusinessRuleType.TERM, Map.of(KEY_TABLE, "tableName", KEY_CONDITION, "conditionText",
                    KEY_VALUE, "valueItems", KEY_COLUMN, "columnName", KEY_ALIASES, "termAliases",
                    KEY_DESCRIPTION, "description", KEY_ENABLED, "enabled"),
            BusinessRuleType.TABLE_DEFAULT_FILTER, Map.of(KEY_CONDITION, "conditionText",
                    KEY_DESCRIPTION, "description", KEY_ENABLED, "enabled"),
            BusinessRuleType.PERIOD_COLUMN, Map.of(KEY_COLUMN, "columnName",
                    KEY_DESCRIPTION, "description", KEY_ENABLED, "enabled"),
            BusinessRuleType.JOIN_WITH, Map.of(KEY_JOIN, "conditionText", KEY_AUTO_INCLUDE, "autoInclude",
                    KEY_DESCRIPTION, "description", KEY_ENABLED, "enabled"),
            BusinessRuleType.COLUMN_VALUES, Map.of(KEY_DESCRIPTION, "description", KEY_ENABLED, "enabled"));

    private static final Set<String> YES = Set.of("예", "true", "y");
    private static final Set<String> NO = Set.of("아니오", "false", "n");

    private BusinessRuleMarkdownParser() {
    }

    /**
     * 파서 결과. 두 목록 모두 파일에 나온 순서다.
     *
     * @param sectionCount "## " 로 시작한 절 수. 제목 오류(알 수 없는 유형 등)가 난 절도 센다.
     *                     절마다 규칙 하나 또는 오류 하나가 되므로, 절 밖 오류를 빼면
     *                     rules 수 + (절에 속한 오류 수) = sectionCount 이다 (QA R1)
     */
    public record ParseResult(List<ParsedRule> rules, List<ImportError> errors, int sectionCount) {
        public ParseResult {
            rules = List.copyOf(rules);
            errors = List.copyOf(errors);
        }
    }

    /**
     * 해석에 성공한 절 하나.
     *
     * @param line        절 제목 행 번호 (1부터)
     * @param headingText "## " 뒤의 제목 원문 (trim)
     * @param request     기존 등록 요청과 같은 모델. 정규화는 검증기에 맡긴다
     * @param fieldLines  요청 필드 이름 -> 그 값을 쓴 행과 양식 키. 값 항목은 "valueItems[i]" (0부터).
     *                    제목에서 온 필드는 제목 행이고 key 가 null 이다 (설계 2.5)
     */
    public record ParsedRule(int line, String headingText, BusinessRuleRequest request,
                             Map<String, FieldLine> fieldLines) {
        public ParsedRule {
            fieldLines = Map.copyOf(fieldLines);
        }
    }

    /** 필드 값을 쓴 행과 양식 키. 제목에서 온 필드와 값 목록 절 코드 행은 key 가 null 이다. */
    public record FieldLine(int line, String key) {
    }

    /**
     * 파서 오류 하나.
     *
     * @param heading 오류가 난 절의 제목 원문. 첫 절 이전이면 null
     * @param key     관련 양식 키. 없으면 null
     */
    public record ImportError(int line, String heading, String key, String message) {
    }

    public static ParseResult parse(String content) {
        Parser parser = new Parser();
        String text = content == null ? "" : content;
        if (!text.isEmpty() && text.charAt(0) == BOM) {
            text = text.substring(1);
        }
        String[] lines = LINE_BREAK.split(text, -1);
        for (int i = 0; i < lines.length; i++) {
            parser.accept(i + 1, lines[i]);
        }
        parser.finish();
        return new ParseResult(parser.rules, parser.errors, parser.sectionCount);
    }

    /** 한 번의 해석 상태. parse 호출마다 새로 만든다. */
    private static final class Parser {
        private final List<ParsedRule> rules = new ArrayList<>();
        private final List<ImportError> errors = new ArrayList<>();
        private boolean inFence;
        private boolean inComment;
        /** 지금 열린 펜스/주석을 연 행. 파일 끝에서 열린 채이면 이 행에 오류를 남긴다 (QA R2). */
        private int openedAt;
        private int sectionCount;
        private Section section;

        /**
         * 행 하나를 처리한다. 순서: 주석/펜스 상태 전환 -> 절 제목 -> 제목 오류 절의 나머지 행 건너뜀 ->
         * 한 줄 길이 -> 나머지. 주석/펜스 안과 제목 오류 절 안에서는 길이 검사를 하지 않는다 (QA R3, R4).
         */
        void accept(int lineNo, String line) {
            String trimmed = line.trim();
            if (inComment) {
                inComment = !trimmed.contains(COMMENT_CLOSE);
                return;
            }
            if (inFence) {
                inFence = !trimmed.startsWith(FENCE);
                return;
            }
            if (trimmed.startsWith(FENCE)) {
                inFence = true;
                openedAt = lineNo;
                return;
            }
            if (trimmed.startsWith(COMMENT_OPEN)) {
                inComment = !trimmed.substring(COMMENT_OPEN.length()).contains(COMMENT_CLOSE);
                openedAt = lineNo;
                return;
            }
            if (trimmed.isEmpty()) {
                return;
            }
            if (line.startsWith("## ")) {
                openSection(lineNo, line);
                return;
            }
            if (section != null && section.skipRest) {
                return; // 제목 오류 뒤의 나머지 행은 오류 연쇄를 막기 위해 건너뛴다
            }
            if (line.length() > MAX_LINE_LENGTH) {
                error(lineNo, null, lineTooLongMessage());
            } else if (line.startsWith("###")) {
                error(lineNo, null, "### 이하 제목은 지원하지 않습니다");
            } else if (line.startsWith("# ")) {
                return; // 문서 제목
            } else if (line.startsWith("- ") || line.startsWith("* ")) {
                item(lineNo, line.substring(2).trim());
            } else if (section != null) {
                error(lineNo, null, Character.isWhitespace(line.charAt(0))
                        ? "들여쓴 행(하위 목록, 여러 줄 값)은 지원하지 않습니다"
                        : "목록(- 키: 값) 형식이 아닙니다");
            }
            // 첫 절 이전의 일반 문장은 무시한다
        }

        private void openSection(int lineNo, String line) {
            closeSection();
            sectionCount++;
            String headingText = line.substring(3).trim();
            if (line.length() > MAX_LINE_LENGTH) {
                section = new Section(lineNo, abbreviate(headingText));
                headingError(lineTooLongMessage());
                return;
            }
            section = new Section(lineNo, headingText);
            int colon = headingText.indexOf(':');
            if (colon < 0) {
                headingError("절 제목은 '## 유형: 대상' 형식이어야 합니다");
                return;
            }
            String typeName = headingText.substring(0, colon).trim();
            String target = headingText.substring(colon + 1).trim();
            BusinessRuleType type = resolveType(typeName);
            if (type == null) {
                headingError("알 수 없는 규칙 유형입니다: " + typeName);
                return;
            }
            if (target.isEmpty()) {
                headingError("절 제목에 대상이 없습니다");
                return;
            }
            section.type = type;
            switch (type) {
                case TERM -> section.put("term", target, lineNo, null);
                case TABLE_DEFAULT_FILTER, PERIOD_COLUMN -> section.put("tableName", target, lineNo, null);
                case JOIN_WITH -> joinTarget(target);
                case COLUMN_VALUES -> columnTarget(target);
            }
        }

        private void joinTarget(String target) {
            int arrow = target.indexOf(JOIN_ARROW);
            String left = arrow < 0 ? "" : target.substring(0, arrow).trim();
            String right = arrow < 0 ? "" : target.substring(arrow + JOIN_ARROW.length()).trim();
            if (left.isEmpty() || right.isEmpty() || right.contains(JOIN_ARROW)) {
                headingError("함께 쓰는 테이블 제목은 '<테이블> -> <함께 쓰는 테이블>' 형식이어야 합니다");
                return;
            }
            section.put("tableName", left, section.line, null);
            section.put("relatedTableName", right, section.line, null);
        }

        private void columnTarget(String target) {
            int dot = target.lastIndexOf('.');
            String table = dot < 0 ? "" : target.substring(0, dot).trim();
            String column = dot < 0 ? "" : target.substring(dot + 1).trim();
            if (table.isEmpty() || column.isEmpty()) {
                headingError("값 목록 제목은 '<테이블>.<컬럼>' 형식이어야 합니다");
                return;
            }
            section.put("tableName", table, section.line, null);
            section.put("columnName", column, section.line, null);
        }

        private void item(int lineNo, String body) {
            if (section == null) {
                error(lineNo, null, "항목행은 '## 유형: 대상' 절 안에 있어야 합니다");
                return;
            }
            int colon = body.indexOf(':');
            String key = colon < 0 ? body : body.substring(0, colon).trim();
            String value = colon < 0 ? null : unwrapBackticks(body.substring(colon + 1).trim());
            if (section.type == BusinessRuleType.COLUMN_VALUES && !isReservedKey(key)) {
                codeRow(lineNo, unwrapBackticks(key), value);
                return;
            }
            if (colon < 0 || key.isEmpty()) {
                error(lineNo, null, "항목은 '- 키: 값' 형식이어야 합니다");
                return;
            }
            String field = KEY_FIELDS.get(section.type).get(key);
            if (field == null) {
                error(lineNo, key, "이 유형에서 쓸 수 없는 키입니다: " + key);
                return;
            }
            if (value.isEmpty()) {
                return; // 빈 값은 키가 없는 것과 같다
            }
            if (KEY_VALUE.equals(key)) {
                termValue(lineNo, value);
                return;
            }
            Integer firstLine = section.keyLines.putIfAbsent(key, lineNo);
            if (firstLine != null) {
                error(lineNo, key, "같은 키가 이미 있습니다: " + key + " (" + firstLine + "행)");
                return;
            }
            if (KEY_AUTO_INCLUDE.equals(key) || KEY_ENABLED.equals(key)) {
                Boolean flag = parseYesNo(value);
                if (flag == null) {
                    error(lineNo, key, key + " 값은 예/아니오 중 하나여야 합니다: " + value);
                    return;
                }
                section.put(field, flag, lineNo, key);
                return;
            }
            section.put(field, value, lineNo, key);
        }

        /** 용어 절 "- 값: 코드" 또는 "- 값: 코드 = 의미". 첫 '=' 에서 나눈다. */
        private void termValue(int lineNo, String value) {
            int eq = value.indexOf('=');
            String code = eq < 0 ? value : value.substring(0, eq).trim();
            String label = eq < 0 ? null : emptyToNull(value.substring(eq + 1).trim());
            if (code.isEmpty()) {
                error(lineNo, KEY_VALUE, "값의 코드가 비어 있습니다");
                return;
            }
            section.addValue(code, label, lineNo, KEY_VALUE);
        }

        /** 값 목록 절 "- 코드: 의미" 또는 "- 코드". */
        private void codeRow(int lineNo, String code, String label) {
            if (code.isEmpty()) {
                error(lineNo, null, "값 목록 행의 코드가 비어 있습니다");
                return;
            }
            section.addValue(code, label == null ? null : emptyToNull(label), lineNo, null);
        }

        /** 파일 끝. 닫히지 않은 펜스/주석이 있으면 연 행에 오류를 남기고 마지막 절을 닫는다 (QA R2). */
        void finish() {
            if (inFence || inComment) {
                String what = inFence ? "코드 펜스(" + FENCE + ")가" : "HTML 주석(" + COMMENT_OPEN + ")이";
                forceError(openedAt, what + " 닫히지 않았습니다. 이 행 뒤의 내용은 해석하지 않았습니다");
            }
            closeSection();
        }

        void closeSection() {
            Section closing = section;
            section = null;
            if (closing == null || closing.hasError) {
                return;
            }
            String missing = missingRequiredKey(closing);
            if (missing != null) {
                errors.add(new ImportError(closing.line, closing.headingText,
                        missing.isEmpty() ? null : missing, missingMessage(closing.type, missing)));
                return;
            }
            rules.add(new ParsedRule(closing.line, closing.headingText, closing.toRequest(), closing.fieldLines));
        }

        /** 빠진 필수 키. 없으면 null, 값 목록 코드 행이 없으면 빈 문자열 (설계 1.3). */
        private static String missingRequiredKey(Section s) {
            return switch (s.type) {
                case TERM -> {
                    if (!s.has("tableName")) {
                        yield KEY_TABLE;
                    }
                    if (!s.has("conditionText") && s.valueItems.isEmpty()) {
                        yield KEY_CONDITION;
                    }
                    yield !s.valueItems.isEmpty() && !s.has("columnName") ? KEY_COLUMN : null;
                }
                case TABLE_DEFAULT_FILTER -> s.has("conditionText") ? null : KEY_CONDITION;
                case PERIOD_COLUMN -> s.has("columnName") ? null : KEY_COLUMN;
                case JOIN_WITH -> null;
                case COLUMN_VALUES -> s.valueItems.isEmpty() ? "" : null;
            };
        }

        private static String missingMessage(BusinessRuleType type, String missing) {
            if (missing.isEmpty()) {
                return "값 목록 절에는 '- 코드: 의미' 행이 1개 이상 필요합니다";
            }
            if (type == BusinessRuleType.TERM && KEY_CONDITION.equals(missing)) {
                return "용어 절에는 '조건' 또는 '값' 중 하나가 필요합니다";
            }
            if (type == BusinessRuleType.TERM && KEY_COLUMN.equals(missing)) {
                return "용어 절에 '값' 을 쓰면 '컬럼' 이 필요합니다";
            }
            return "필수 키가 없습니다: " + missing;
        }

        private void headingError(String message) {
            section.skipRest = true;
            error(section.line, null, message);
        }

        /** 오류를 남긴다. 절 안이면 그 절의 첫 오류만 남긴다 (QA R1, 설계 3.4). */
        private void error(int lineNo, String key, String message) {
            if (section != null && section.hasError) {
                return;
            }
            forceError(lineNo, key, message);
        }

        private void forceError(int lineNo, String message) {
            forceError(lineNo, null, message);
        }

        private void forceError(int lineNo, String key, String message) {
            String heading = null;
            if (section != null) {
                section.hasError = true;
                heading = section.headingText;
            }
            errors.add(new ImportError(lineNo, heading, key, message));
        }

        private static String lineTooLongMessage() {
            return "한 줄은 " + MAX_LINE_LENGTH + "자를 넘을 수 없습니다";
        }
    }

    /** 열린 절 하나의 누적 상태. */
    private static final class Section {
        private final int line;
        private final String headingText;
        private final Map<String, Object> fields = new HashMap<>();
        private final Map<String, FieldLine> fieldLines = new LinkedHashMap<>();
        private final Map<String, Integer> keyLines = new HashMap<>();
        private final List<BusinessRuleValueItem> valueItems = new ArrayList<>();
        private BusinessRuleType type;
        private boolean hasError;
        private boolean skipRest;

        Section(int line, String headingText) {
            this.line = line;
            this.headingText = headingText;
        }

        void put(String field, Object value, int lineNo, String key) {
            fields.put(field, value);
            fieldLines.put(field, new FieldLine(lineNo, key));
        }

        void addValue(String code, String label, int lineNo, String key) {
            fieldLines.put("valueItems[" + valueItems.size() + "]", new FieldLine(lineNo, key));
            valueItems.add(new BusinessRuleValueItem(code, label));
        }

        boolean has(String field) {
            return fields.containsKey(field);
        }

        BusinessRuleRequest toRequest() {
            return new BusinessRuleRequest(type.name(), text("term"), text("termAliases"), text("tableName"),
                    text("columnName"), text("relatedTableName"), text("conditionText"), List.copyOf(valueItems),
                    (Boolean) fields.get("autoInclude"), text("description"), (Boolean) fields.get("enabled"));
        }

        private String text(String field) {
            return (String) fields.get(field);
        }
    }

    private static BusinessRuleType resolveType(String typeName) {
        BusinessRuleType alias = TYPE_ALIASES.get(typeName);
        if (alias != null) {
            return alias;
        }
        String upper = typeName.toUpperCase(Locale.ROOT);
        for (BusinessRuleType type : BusinessRuleType.values()) {
            if (type.name().equals(upper)) {
                return type;
            }
        }
        return null;
    }

    private static boolean isReservedKey(String key) {
        return KEY_DESCRIPTION.equals(key) || KEY_ENABLED.equals(key);
    }

    private static Boolean parseYesNo(String value) {
        String normalized = value.toLowerCase(Locale.ROOT);
        if (YES.contains(normalized)) {
            return Boolean.TRUE;
        }
        return NO.contains(normalized) ? Boolean.FALSE : null;
    }

    /** 값 전체가 백틱 한 쌍으로만 감싸여 있으면 벗긴다 (설계 1.2). */
    private static String unwrapBackticks(String value) {
        if (value.length() >= 2 && value.startsWith("`") && value.endsWith("`")
                && value.indexOf('`', 1) == value.length() - 1) {
            return value.substring(1, value.length() - 1).trim();
        }
        return value;
    }

    /** 앞 MAX_HEADING_ECHO 자만 남긴다. 그보다 길 때만 "..." 을 붙인다 (공백으로 긴 행이 된 짧은 제목 대비, QA B1). */
    private static String abbreviate(String text) {
        return text.length() <= MAX_HEADING_ECHO ? text : text.substring(0, MAX_HEADING_ECHO) + ELLIPSIS;
    }

    private static String emptyToNull(String value) {
        return value.isEmpty() ? null : value;
    }
}
