package com.autoerd.domain.sql.model;

import com.autoerd.domain.businessrule.model.BusinessRuleType;

import java.util.List;
import java.util.Objects;

/**
 * Step2 프롬프트에 넣을 프로젝트 업무 규칙 한 건 (이슈 #24). 렌더링은 SqlPromptBuilder 몫이다.
 *
 * <p>{@link SqlGenerationRequest#businessRules()} 에 들어오는 목록은 다음을 보장한다.
 * <ul>
 *   <li>사용 중(enabled)이고 대상 테이블/컬럼/함께 쓰는 테이블이 현재 메타데이터에 모두 있는 규칙만 들어온다.</li>
 *   <li>tableName 은 Step2 에 넘기는 테이블 중 하나다. JOIN_WITH 는 relatedTableName 도 그렇다.</li>
 *   <li>우선순위 순으로 정렬되어 있다: 질의 매칭 TERM -> TABLE_DEFAULT_FILTER -> PERIOD_COLUMN
 *       -> 매칭 안 된 TERM -> COLUMN_VALUES -> JOIN_WITH. 같은 순위 안에서는 ruleId 오름차순이다.</li>
 *   <li>문자 상한(app.llm.business-rules.max-chars)에 맞게 이미 잘린 목록이다.</li>
 *   <li>각 문자열 필드는 줄바꿈이 없다 (등록 시 검증).</li>
 * </ul>
 *
 * @param ruleId           규칙 ID
 * @param ruleType         규칙 유형 (non-null)
 * @param matchedInQuery   TERM 의 용어나 별칭이 질의에 들어 있으면 true. 다른 유형은 항상 false
 * @param term             용어. TERM 에만 있고 다른 유형은 null
 * @param tableName        대상 테이블 (non-null). 메타데이터에 저장된 표기
 * @param columnName       대상 컬럼 (nullable). PERIOD_COLUMN, COLUMN_VALUES 는 항상 있고 TERM 은 선택
 * @param relatedTableName 함께 쓰는 테이블. JOIN_WITH 에만 있고 다른 유형은 null
 * @param conditionText    조건식 (nullable). TERM 조건, TABLE_DEFAULT_FILTER 기본 조건(항상 있음), JOIN_WITH 조인 조건(선택)
 * @param valueItems       값 목록 (non-null, 비어 있을 수 있음). COLUMN_VALUES 는 1개 이상, TERM 은 선택
 * @param description      보조 설명 (nullable)
 */
public record PromptBusinessRule(
        Long ruleId,
        BusinessRuleType ruleType,
        boolean matchedInQuery,
        String term,
        String tableName,
        String columnName,
        String relatedTableName,
        String conditionText,
        List<ValueItem> valueItems,
        String description
) {

    public PromptBusinessRule {
        Objects.requireNonNull(ruleType, "ruleType");
        Objects.requireNonNull(tableName, "tableName");
        valueItems = valueItems == null ? List.of() : List.copyOf(valueItems);
    }

    /**
     * @param code  코드 값 (non-null)
     * @param label 의미 (nullable)
     */
    public record ValueItem(String code, String label) {
    }
}
