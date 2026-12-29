package com.autoerd.application.businessrule;

import com.autoerd.domain.businessrule.model.BusinessRuleType;
import com.autoerd.exception.AppException;

import java.util.List;

/**
 * 업무 규칙을 가져오기 양식 Markdown 으로 쓰는 {@link BusinessRuleMarkdownParser} 의 역 (이슈 #36 설계 D3, W5).
 *
 * <p>기본값(사용 예, 자동 포함 아니오)과 빈 필드는 쓰지 않는다. 양식으로 표현할 수 없는 값(값 목록 코드의 콜론,
 * 용어 값 코드의 '=', 전체가 백틱 한 쌍인 값 등)이 다른 내용으로 바뀌어 나가지 않도록, 쓴 절을 파서로 다시 읽어
 * 원래 규칙과 다르면 절 대신 규칙 ID 를 적은 주석을 남긴다.
 */
final class BusinessRuleMarkdownWriter {

    private static final String TITLE = "# 업무 규칙\n";
    private static final String EMPTY_NOTICE = "<!-- 등록된 업무 규칙이 없습니다 -->\n";

    private BusinessRuleMarkdownWriter() {
    }

    /**
     * @param omittedCount 양식으로 표현할 수 없어 주석으로 대신한 규칙 수
     */
    record WriteResult(String markdown, int omittedCount) {
    }

    static WriteResult write(List<BusinessRuleResponse> rules) {
        StringBuilder out = new StringBuilder(TITLE);
        if (rules.isEmpty()) {
            out.append('\n').append(EMPTY_NOTICE);
        }
        int omitted = 0;
        for (BusinessRuleResponse rule : rules) {
            String section = section(rule);
            boolean restorable = isRestorable(section, rule);
            out.append('\n').append(restorable ? section : omittedNotice(rule));
            omitted += restorable ? 0 : 1;
        }
        return new WriteResult(out.toString(), omitted);
    }

    private static String section(BusinessRuleResponse rule) {
        StringBuilder out = new StringBuilder("## ")
                .append(typeName(rule.ruleType())).append(": ").append(target(rule)).append('\n');
        switch (rule.ruleType()) {
            case TERM -> {
                field(out, BusinessRuleMarkdownParser.KEY_TABLE, rule.tableName());
                field(out, BusinessRuleMarkdownParser.KEY_CONDITION, rule.conditionText());
                field(out, BusinessRuleMarkdownParser.KEY_COLUMN, rule.columnName());
                for (BusinessRuleValueItem item : rule.valueItems()) {
                    field(out, BusinessRuleMarkdownParser.KEY_VALUE,
                            item.label() == null ? item.code() : item.code() + " = " + item.label());
                }
                field(out, BusinessRuleMarkdownParser.KEY_ALIASES, rule.termAliases());
            }
            case TABLE_DEFAULT_FILTER -> field(out, BusinessRuleMarkdownParser.KEY_CONDITION, rule.conditionText());
            case PERIOD_COLUMN -> field(out, BusinessRuleMarkdownParser.KEY_COLUMN, rule.columnName());
            case JOIN_WITH -> {
                field(out, BusinessRuleMarkdownParser.KEY_JOIN, rule.conditionText());
                field(out, BusinessRuleMarkdownParser.KEY_AUTO_INCLUDE, rule.autoInclude() ? "예" : null);
            }
            case COLUMN_VALUES -> rule.valueItems().forEach(item -> codeRow(out, item));
        }
        field(out, BusinessRuleMarkdownParser.KEY_DESCRIPTION, rule.description());
        field(out, BusinessRuleMarkdownParser.KEY_ENABLED, rule.enabled() ? null : "아니오");
        return out.toString();
    }

    private static String typeName(BusinessRuleType type) {
        return switch (type) {
            case TERM -> "용어";
            case TABLE_DEFAULT_FILTER -> "기본 조건";
            case PERIOD_COLUMN -> "기간 기준";
            case JOIN_WITH -> "함께 쓰는 테이블";
            case COLUMN_VALUES -> "값 목록";
        };
    }

    private static String target(BusinessRuleResponse rule) {
        return switch (rule.ruleType()) {
            case TERM -> rule.term();
            case TABLE_DEFAULT_FILTER, PERIOD_COLUMN -> rule.tableName();
            case JOIN_WITH -> rule.tableName() + " " + BusinessRuleMarkdownParser.JOIN_ARROW + " "
                    + rule.relatedTableName();
            case COLUMN_VALUES -> rule.tableName() + "." + rule.columnName();
        };
    }

    private static void field(StringBuilder out, String key, String value) {
        if (value != null) {
            out.append("- ").append(key).append(": ").append(value).append('\n');
        }
    }

    /** 예약 키(설명, 사용)와 같은 코드는 백틱으로 감싸야 코드로 읽힌다. */
    private static void codeRow(StringBuilder out, BusinessRuleValueItem item) {
        String code = BusinessRuleMarkdownParser.isReservedKey(item.code()) ? "`" + item.code() + "`" : item.code();
        out.append("- ").append(code);
        if (item.label() != null) {
            out.append(": ").append(item.label());
        }
        out.append('\n');
    }

    /** 쓴 절을 가져오기와 같은 파서와 검증기로 읽었을 때 원래 규칙과 같은지. */
    private static boolean isRestorable(String section, BusinessRuleResponse rule) {
        BusinessRuleMarkdownParser.ParseResult parsed = BusinessRuleMarkdownParser.parse(section);
        if (!parsed.errors().isEmpty() || parsed.rules().size() != 1) {
            return false;
        }
        BusinessRuleDraft original = new BusinessRuleDraft(rule.ruleType(), rule.term(), rule.termAliases(),
                rule.tableName(), rule.columnName(), rule.relatedTableName(), rule.conditionText(),
                rule.valueItems(), rule.autoInclude(), rule.description(), rule.enabled());
        try {
            return original.equals(BusinessRuleValidator.validate(parsed.rules().get(0).request()));
        } catch (AppException e) {
            return false; // 검증을 통과하지 못하는 절은 가져올 수 없으므로 주석으로 알린다
        }
    }

    /** 규칙 내용은 주석을 닫는 문자열을 담을 수 있어 쓰지 않는다. */
    private static String omittedNotice(BusinessRuleResponse rule) {
        return "<!-- 내보내지 못한 규칙: 규칙 ID " + rule.id() + " (" + typeName(rule.ruleType())
                + "). 양식으로 표현할 수 없는 값이 있습니다. 화면에서 확인하십시오 -->\n";
    }
}
