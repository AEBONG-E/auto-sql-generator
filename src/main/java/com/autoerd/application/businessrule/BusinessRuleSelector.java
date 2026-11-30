package com.autoerd.application.businessrule;

import com.autoerd.domain.businessrule.model.BusinessRuleTargetStatus;
import com.autoerd.domain.businessrule.model.BusinessRuleType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 업무 규칙 선택 로직 (이슈 #24 설계 6.1, LLM 무관 순수 함수).
 *
 * <p>용어 매칭 -> 강제 포함 테이블, JOIN_WITH(autoInclude) 1-hop 자동 포함(상한 3),
 * 선택 테이블 기준 주입 대상 선택, 문자 상한에 따른 우선순위 절단.
 * preview API 와 SQL 생성 흐름이 같은 이 로직을 쓴다.
 */
final class BusinessRuleSelector {

    static final int MAX_AUTO_INCLUDED_TABLES = 3;
    /** 규칙 1건당 렌더링 접두어(유형 표시, 구분 기호 등) 근사치. 문자 상한 계산에만 쓴다. */
    static final int RULE_OVERHEAD_CHARS = 20;
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private BusinessRuleSelector() {
    }

    /**
     * @param rules       프로젝트의 미삭제 규칙 전체 (targetStatus 계산 완료)
     * @param query       사용자 질의
     * @param givenTables Step1 결과를 대신하는 테이블 (메타데이터 원래 표기로 정규화된 것)
     */
    static BusinessRulePreviewResponse select(List<BusinessRuleResponse> rules, String query, List<String> givenTables) {
        return select(rules, query, givenTables, Integer.MAX_VALUE);
    }

    /**
     * @param maxChars 주입 규칙의 문자 상한 ({@link #contentLength} 합 기준)
     */
    static BusinessRulePreviewResponse select(List<BusinessRuleResponse> rules, String query, List<String> givenTables,
                                              int maxChars) {
        List<BusinessRuleResponse> active = rules.stream()
                .filter(BusinessRuleResponse::enabled)
                .filter(r -> r.targetStatus() == BusinessRuleTargetStatus.OK)
                .toList();
        int skipped = (int) rules.stream()
                .filter(BusinessRuleResponse::enabled)
                .filter(r -> r.targetStatus() != BusinessRuleTargetStatus.OK)
                .count();

        // 1. 용어 매칭 -> 강제 포함
        String normalizedQuery = normalize(query);
        List<BusinessRulePreviewResponse.TermMatch> matches = new ArrayList<>();
        Map<String, String> forced = new LinkedHashMap<>();
        for (BusinessRuleResponse rule : active) {
            if (rule.ruleType() != BusinessRuleType.TERM) {
                continue;
            }
            String matched = matchedText(rule, normalizedQuery);
            if (matched != null) {
                matches.add(new BusinessRulePreviewResponse.TermMatch(
                        rule.id(), rule.term(), matched, rule.tableName()));
                forced.putIfAbsent(MetadataNameIndex.key(rule.tableName()), rule.tableName());
            }
        }

        Map<String, String> base = new LinkedHashMap<>();
        givenTables.forEach(t -> base.putIfAbsent(MetadataNameIndex.key(t), t));
        forced.forEach(base::putIfAbsent);

        // 2. JOIN_WITH autoInclude 1-hop (base 기준, 상한 3)
        Map<String, String> autoIncluded = new LinkedHashMap<>();
        for (BusinessRuleResponse rule : active) {
            if (autoIncluded.size() >= MAX_AUTO_INCLUDED_TABLES) {
                break;
            }
            if (rule.ruleType() != BusinessRuleType.JOIN_WITH || !rule.autoInclude()) {
                continue;
            }
            String related = MetadataNameIndex.key(rule.relatedTableName());
            if (base.containsKey(MetadataNameIndex.key(rule.tableName())) && !base.containsKey(related)) {
                autoIncluded.putIfAbsent(related, rule.relatedTableName());
            }
        }

        Map<String, String> selected = new LinkedHashMap<>(base);
        autoIncluded.forEach(selected::putIfAbsent);

        // 3. 주입 대상: 선택 테이블에 걸린 규칙. JOIN_WITH 는 양쪽이 모두 선택된 경우만.
        Set<Long> matchedIds = new HashSet<>();
        matches.forEach(m -> matchedIds.add(m.ruleId()));
        List<BusinessRuleResponse> candidates = active.stream()
                .filter(r -> selected.containsKey(MetadataNameIndex.key(r.tableName())))
                .filter(r -> r.ruleType() != BusinessRuleType.JOIN_WITH
                        || selected.containsKey(MetadataNameIndex.key(r.relatedTableName())))
                .sorted(Comparator.comparingInt((BusinessRuleResponse r) -> priority(r, matchedIds.contains(r.id()))))
                .toList();

        // 4. 문자 상한: 우선순위 순으로 담고, 들어가지 않는 규칙은 빼고 다음 규칙을 본다.
        List<BusinessRuleResponse> injected = new ArrayList<>();
        long used = 0;
        for (BusinessRuleResponse rule : candidates) {
            int length = contentLength(rule);
            if (used + length <= maxChars) {
                injected.add(rule);
                used += length;
            }
        }

        return new BusinessRulePreviewResponse(
                List.copyOf(matches),
                List.copyOf(forced.values()),
                List.copyOf(autoIncluded.values()),
                List.copyOf(selected.values()),
                List.copyOf(injected),
                skipped,
                candidates.size() - injected.size());
    }

    /**
     * 절단 우선순위 (작을수록 먼저): 질의 매칭 TERM -> DEFAULT FILTER -> PERIOD COLUMN -> 매칭 안 된 TERM
     * -> VALUES -> JOIN. 정렬이 안정적이므로 같은 순위 안에서는 입력 순서(id 오름차순)를 유지한다.
     */
    static int priority(BusinessRuleResponse rule, boolean matchedInQuery) {
        return switch (rule.ruleType()) {
            case TERM -> matchedInQuery ? 0 : 3;
            case TABLE_DEFAULT_FILTER -> 1;
            case PERIOD_COLUMN -> 2;
            case COLUMN_VALUES -> 4;
            case JOIN_WITH -> 5;
        };
    }

    /**
     * 문자 상한 계산용 규칙 길이: 프롬프트에 들어갈 내용 필드 길이 합 + {@link #RULE_OVERHEAD_CHARS}.
     * 실제 렌더링 문자열 길이와는 다를 수 있는 근사치다.
     */
    static int contentLength(BusinessRuleResponse rule) {
        int length = RULE_OVERHEAD_CHARS
                + len(rule.term()) + len(rule.tableName()) + len(rule.columnName())
                + len(rule.relatedTableName()) + len(rule.conditionText()) + len(rule.description());
        if (rule.valueItems() != null) {
            for (BusinessRuleValueItem item : rule.valueItems()) {
                length += len(item.code()) + len(item.label());
            }
        }
        return length;
    }

    private static int len(String text) {
        return text == null ? 0 : text.length();
    }

    /** 공백 제거 + 대소문자 무시 부분 문자열. 용어를 먼저, 그다음 별칭을 본다. */
    private static String matchedText(BusinessRuleResponse rule, String normalizedQuery) {
        List<String> candidates = new ArrayList<>();
        candidates.add(rule.term());
        if (rule.termAliases() != null) {
            for (String alias : rule.termAliases().split(",")) {
                candidates.add(alias.trim());
            }
        }
        for (String candidate : candidates) {
            String normalized = normalize(candidate);
            if (!normalized.isEmpty() && normalizedQuery.contains(normalized)) {
                return candidate;
            }
        }
        return null;
    }

    static String normalize(String text) {
        return text == null ? "" : WHITESPACE.matcher(text).replaceAll("").toLowerCase(Locale.ROOT);
    }
}
