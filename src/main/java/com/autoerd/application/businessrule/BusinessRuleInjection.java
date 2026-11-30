package com.autoerd.application.businessrule;

import com.autoerd.domain.sql.model.PromptBusinessRule;

import java.util.List;

/**
 * Step1 결과에 업무 규칙을 반영한 결과 (이슈 #24).
 *
 * @param selectedTables     Step2 에 넘길 테이블: Step1 결과(순서 유지) + 용어 매칭 테이블 + JOIN_WITH 자동 포함 테이블.
 *                           더할 것이 없으면 Step1 결과와 같은 목록이다
 * @param forcedTables       질의에 용어/별칭이 들어 있어 포함된 테이블
 * @param autoIncludedTables JOIN_WITH(autoInclude) 로 더한 테이블 (1-hop, 최대 3개)
 * @param promptRules        Step2 에 넣을 규칙 (정렬/절단 완료)
 * @param skippedRuleCount   사용 중이지만 대상 없음(targetStatus != OK)이라 빠진 규칙 수
 * @param truncatedRuleCount 문자 상한 때문에 빠진 규칙 수
 */
public record BusinessRuleInjection(
        List<String> selectedTables,
        List<String> forcedTables,
        List<String> autoIncludedTables,
        List<PromptBusinessRule> promptRules,
        int skippedRuleCount,
        int truncatedRuleCount
) {
}
