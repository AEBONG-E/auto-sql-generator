package com.autoerd.application.businessrule;

/**
 * 가져오기 미리보기에서 오류 없이 해석/검증된 규칙 절 하나 (이슈 #36 설계 3.4, 5.1).
 *
 * @param line           절 제목 행 번호 (1부터)
 * @param heading        "## " 뒤의 제목 원문
 * @param existingRuleId SKIP_SAME, CONFLICT 이면 기존 규칙 ID. CREATE 이면 null
 * @param rule           검증기 정규화와 메타데이터 원래 표기를 적용한 값 (등록될 그대로)
 */
public record BusinessRuleImportItem(
        int line,
        String heading,
        BusinessRuleImportAction action,
        Long existingRuleId,
        BusinessRuleRequest rule
) {
}
