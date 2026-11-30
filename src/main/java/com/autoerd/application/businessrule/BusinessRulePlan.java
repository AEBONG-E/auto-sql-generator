package com.autoerd.application.businessrule;

import com.autoerd.domain.sql.model.PromptBusinessRule;
import com.autoerd.domain.sql.model.SqlTableResolutionRequest;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 질의 하나에 대한 업무 규칙 적용 계획 (이슈 #24 설계 6.2, 6.3).
 *
 * <p>Step1 전에는 {@link #forcedTables()} 와 {@link #termHints()} 를, Step1 후에는
 * {@link #afterStep1(List)} 를 쓴다. 선택 로직은 preview API 와 같은 {@link BusinessRuleSelector} 다.
 * 테이블/컬럼명은 현재 메타데이터의 표기로 바꿔 돌려준다.
 */
public final class BusinessRulePlan {

    private final List<BusinessRuleResponse> rules;
    private final String query;
    private final MetadataNameIndex index;
    private final int maxChars;
    private final BusinessRulePreviewResponse beforeStep1;

    BusinessRulePlan(List<BusinessRuleResponse> rules, String query, MetadataNameIndex index, int maxChars) {
        this.rules = List.copyOf(rules);
        this.query = query;
        this.index = index;
        this.maxChars = maxChars;
        this.beforeStep1 = BusinessRuleSelector.select(this.rules, query, List.of(), maxChars);
    }

    /** 프로젝트에 (사용 여부와 무관하게) 삭제되지 않은 규칙이 있으면 true. */
    public boolean hasRules() {
        return !rules.isEmpty();
    }

    /** 질의에 용어/별칭이 들어 있는 TERM 규칙의 테이블. Step1 후보에 강제로 넣는다. */
    public List<String> forcedTables() {
        return normalizeTables(beforeStep1.forcedTables());
    }

    /** Step1 프롬프트 힌트. 같은 (용어, 테이블)은 한 번만 넣는다. */
    public List<SqlTableResolutionRequest.TermHint> termHints() {
        Set<SqlTableResolutionRequest.TermHint> hints = new LinkedHashSet<>();
        for (BusinessRulePreviewResponse.TermMatch match : beforeStep1.matchedTerms()) {
            hints.add(new SqlTableResolutionRequest.TermHint(match.term(), tableName(match.tableName())));
        }
        return List.copyOf(hints);
    }

    /**
     * @param step1Tables Step1 이 고른 테이블 (후보 표기)
     */
    public BusinessRuleInjection afterStep1(List<String> step1Tables) {
        BusinessRulePreviewResponse selection = BusinessRuleSelector.select(rules, query, step1Tables, maxChars);
        List<String> forced = normalizeTables(selection.forcedTables());
        List<String> autoIncluded = normalizeTables(selection.autoIncludedTables());

        List<String> selected = new ArrayList<>(step1Tables);
        Set<String> keys = new HashSet<>();
        step1Tables.forEach(t -> keys.add(MetadataNameIndex.key(t)));
        Stream.concat(forced.stream(), autoIncluded.stream())
                .filter(t -> keys.add(MetadataNameIndex.key(t)))
                .forEach(selected::add);

        Set<Long> matchedIds = new HashSet<>();
        selection.matchedTerms().forEach(m -> matchedIds.add(m.ruleId()));
        List<PromptBusinessRule> promptRules = selection.rules().stream()
                .map(r -> toPromptRule(r, matchedIds.contains(r.id())))
                .toList();

        return new BusinessRuleInjection(List.copyOf(selected), forced, autoIncluded, promptRules,
                selection.skippedRuleCount(), selection.truncatedRuleCount());
    }

    private PromptBusinessRule toPromptRule(BusinessRuleResponse rule, boolean matchedInQuery) {
        String table = tableName(rule.tableName());
        String column = rule.columnName() == null ? null
                : index.column(table, rule.columnName()).orElse(rule.columnName());
        String related = rule.relatedTableName() == null ? null : tableName(rule.relatedTableName());
        List<PromptBusinessRule.ValueItem> values = rule.valueItems() == null ? List.of()
                : rule.valueItems().stream()
                .map(v -> new PromptBusinessRule.ValueItem(v.code(), v.label()))
                .toList();
        return new PromptBusinessRule(rule.id(), rule.ruleType(), matchedInQuery, rule.term(), table, column,
                related, rule.conditionText(), values, rule.description());
    }

    private List<String> normalizeTables(List<String> names) {
        return names.stream().map(this::tableName).toList();
    }

    private String tableName(String name) {
        return index.table(name).orElse(name);
    }
}
