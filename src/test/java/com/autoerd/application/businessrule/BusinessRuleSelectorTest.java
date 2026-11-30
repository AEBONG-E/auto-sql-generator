package com.autoerd.application.businessrule;

import com.autoerd.domain.businessrule.model.BusinessRuleTargetStatus;
import com.autoerd.domain.businessrule.model.BusinessRuleType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 이슈 #24: 선택 로직 (W1 preview 최소 구현, W2 우선순위 정렬과 문자 상한 절단).
 */
class BusinessRuleSelectorTest {

    private static BusinessRuleResponse rule(long id, BusinessRuleType type, String table, String related,
                                             boolean autoInclude, boolean enabled, BusinessRuleTargetStatus status) {
        return new BusinessRuleResponse(id, type, type == BusinessRuleType.TERM ? "취소 주문" : null, null,
                table, null, related, "a = 1", List.of(), autoInclude, null, enabled, status, null, null);
    }

    private static BusinessRuleResponse join(long id, String table, String related) {
        return rule(id, BusinessRuleType.JOIN_WITH, table, related, true, true, BusinessRuleTargetStatus.OK);
    }

    @Test
    @DisplayName("JOIN_WITH 자동 포함은 1-hop 이고 최대 3개다")
    void autoInclude_isOneHopAndCapped() {
        List<BusinessRuleResponse> rules = List.of(
                join(1, "shop_order", "t1"),
                join(2, "shop_order", "t2"),
                join(3, "t1", "t9"),          // 1-hop 이 아니므로 제외
                join(4, "shop_order", "t3"),
                join(5, "shop_order", "t4")); // 상한 초과

        BusinessRulePreviewResponse result = BusinessRuleSelector.select(rules, "x", List.of("shop_order"));

        assertThat(result.autoIncludedTables()).containsExactly("t1", "t2", "t3");
        assertThat(result.selectedTables()).containsExactly("shop_order", "t1", "t2", "t3");
        assertThat(result.rules()).extracting(BusinessRuleResponse::id).containsExactly(1L, 2L, 4L);
    }

    @Test
    @DisplayName("비활성 규칙과 대상 없음 규칙은 매칭/주입에서 빠지고, 대상 없음만 skippedRuleCount 에 센다")
    void disabledAndMissingAreExcluded() {
        List<BusinessRuleResponse> rules = List.of(
                rule(1, BusinessRuleType.TERM, "shop_order", null, false, false, BusinessRuleTargetStatus.OK),
                rule(2, BusinessRuleType.TERM, "shop_order", null, false, true, BusinessRuleTargetStatus.TABLE_MISSING),
                rule(3, BusinessRuleType.JOIN_WITH, "shop_order", "shop_payment", false, true,
                        BusinessRuleTargetStatus.OK));

        BusinessRulePreviewResponse result = BusinessRuleSelector.select(rules, "취소 주문", List.of("shop_order"));

        assertThat(result.matchedTerms()).isEmpty();
        assertThat(result.autoIncludedTables()).isEmpty();
        // JOIN_WITH 는 related 가 선택되지 않았으므로 주입하지 않는다
        assertThat(result.rules()).isEmpty();
        assertThat(result.skippedRuleCount()).isEqualTo(1);
    }

    private static BusinessRuleResponse typed(long id, BusinessRuleType type, String term, String condition) {
        return new BusinessRuleResponse(id, type, term, null, "shop_order", null,
                type == BusinessRuleType.JOIN_WITH ? "shop_payment" : null, condition, List.of(), false, null,
                true, BusinessRuleTargetStatus.OK, null, null);
    }

    @Test
    @DisplayName("주입 규칙은 매칭 TERM -> DEFAULT FILTER -> PERIOD -> 미매칭 TERM -> VALUES -> JOIN 순, 같은 순위는 id 순이다")
    void injected_sortedByPriority() {
        List<BusinessRuleResponse> rules = List.of(
                typed(1, BusinessRuleType.JOIN_WITH, null, null),
                typed(2, BusinessRuleType.COLUMN_VALUES, null, null),
                typed(3, BusinessRuleType.TERM, "결제대기 주문", "x"),
                typed(4, BusinessRuleType.PERIOD_COLUMN, null, null),
                typed(5, BusinessRuleType.TABLE_DEFAULT_FILTER, null, "x"),
                typed(6, BusinessRuleType.TERM, "취소 주문", "x"),
                typed(7, BusinessRuleType.TABLE_DEFAULT_FILTER, null, "y"));

        BusinessRulePreviewResponse result = BusinessRuleSelector.select(
                rules, "취소주문 목록", List.of("shop_order", "shop_payment"), 100_000);

        assertThat(result.rules()).extracting(BusinessRuleResponse::id).containsExactly(6L, 5L, 7L, 4L, 3L, 2L, 1L);
        assertThat(result.truncatedRuleCount()).isZero();
    }

    @Test
    @DisplayName("문자 상한을 넘는 규칙은 빼고 다음 우선순위 규칙을 계속 담으며, 뺀 건수를 센다")
    void truncation_skipsOverflowingRulesAndCounts() {
        String longCondition = "x".repeat(200);
        List<BusinessRuleResponse> rules = List.of(
                typed(1, BusinessRuleType.TERM, "취소 주문", longCondition),   // 20+5+10+200 = 235
                typed(2, BusinessRuleType.TABLE_DEFAULT_FILTER, null, "a = 1"), // 20+10+5 = 35
                typed(3, BusinessRuleType.PERIOD_COLUMN, null, null),            // 20+10 = 30
                typed(4, BusinessRuleType.COLUMN_VALUES, null, null));           // 20+10 = 30

        BusinessRulePreviewResponse result = BusinessRuleSelector.select(rules, "취소 주문", List.of("shop_order"), 70);

        assertThat(result.rules()).extracting(BusinessRuleResponse::id).containsExactly(2L, 3L);
        assertThat(result.truncatedRuleCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("규칙 길이는 내용 필드 길이 합 + 접두어 근사치 20 이다")
    void contentLength_sumsFieldsAndOverhead() {
        BusinessRuleResponse rule = new BusinessRuleResponse(1L, BusinessRuleType.COLUMN_VALUES, null, null,
                "shop_order", "order_status", null, null,
                List.of(new BusinessRuleValueItem("C1", "고객 취소"), new BusinessRuleValueItem("P1", null)),
                false, "설명", true, BusinessRuleTargetStatus.OK, null, null);

        assertThat(BusinessRuleSelector.contentLength(rule)).isEqualTo(20 + 10 + 12 + 2 + 5 + 2 + 2);
    }

    @Test
    @DisplayName("용어/별칭 매칭은 공백 제거, 대소문자 무시 부분 문자열이며 용어 다음 별칭 순으로 본다")
    void termMatching_ignoresWhitespaceAndCase() {
        BusinessRuleResponse term = new BusinessRuleResponse(1L, BusinessRuleType.TERM, "VIP 회원", "우수 고객, 골드회원",
                "shop_member", null, null, "grade = 'V'", List.of(), false, null, true,
                BusinessRuleTargetStatus.OK, null, null);

        assertThat(BusinessRuleSelector.select(List.of(term), "vip회원 목록", List.of()).matchedTerms())
                .extracting(BusinessRulePreviewResponse.TermMatch::matchedText).containsExactly("VIP 회원");
        assertThat(BusinessRuleSelector.select(List.of(term), "골드 회원 수", List.of()).matchedTerms())
                .extracting(BusinessRulePreviewResponse.TermMatch::matchedText).containsExactly("골드회원");
        BusinessRulePreviewResponse none = BusinessRuleSelector.select(List.of(term), "회원 수", List.of());
        assertThat(none.matchedTerms()).isEmpty();
        assertThat(none.forcedTables()).isEmpty();
    }
}
