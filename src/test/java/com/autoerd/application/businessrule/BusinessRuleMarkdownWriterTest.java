package com.autoerd.application.businessrule;

import com.autoerd.application.businessrule.BusinessRuleMarkdownWriter.WriteResult;
import com.autoerd.domain.businessrule.model.BusinessRuleTargetStatus;
import com.autoerd.domain.businessrule.model.BusinessRuleType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 이슈 #36 W5: 업무 규칙 Markdown 직렬화기. Spring 없이 실행한다. 예시 값은 모두 가상 데이터다.
 */
class BusinessRuleMarkdownWriterTest {

    private static BusinessRuleResponse rule(BusinessRuleType type, String term, String aliases, String table,
                                             String column, String related, String condition,
                                             List<BusinessRuleValueItem> values, boolean autoInclude,
                                             String description, boolean enabled) {
        return new BusinessRuleResponse(7L, type, term, aliases, table, column, related, condition, values,
                autoInclude, description, enabled, BusinessRuleTargetStatus.values()[0], null, null);
    }

    private static BusinessRuleResponse columnValues(String table, String column, String code, String label) {
        return rule(BusinessRuleType.COLUMN_VALUES, null, null, table, column, null, null,
                List.of(new BusinessRuleValueItem(code, label)), false, null, true);
    }

    private static BusinessRuleResponse termValue(String code, String label) {
        return rule(BusinessRuleType.TERM, "휴면 회원", null, "shop_member", "member_status", null, null,
                List.of(new BusinessRuleValueItem(code, label)), false, null, true);
    }

    private static BusinessRuleResponse filter(String condition) {
        return rule(BusinessRuleType.TABLE_DEFAULT_FILTER, null, null, "shop_order", null, null, condition,
                List.of(), false, null, true);
    }

    @Test
    @DisplayName("유형별로 양식 예시와 같은 절을 쓰고 기본값과 빈 필드는 쓰지 않는다")
    void writesSections() {
        WriteResult result = BusinessRuleMarkdownWriter.write(List.of(
                rule(BusinessRuleType.TERM, "휴면 회원", "잠든 회원, 미접속 회원", "shop_member", "member_status", null,
                        "member_id > 0", List.of(new BusinessRuleValueItem("D", "휴면"),
                                new BusinessRuleValueItem("S", null)), false, "1년 이상 미접속", false),
                filter("deleted_yn = 'N'"),
                rule(BusinessRuleType.PERIOD_COLUMN, null, null, "shop_order", "ordered_at", null, null,
                        List.of(), false, null, true),
                rule(BusinessRuleType.JOIN_WITH, null, null, "shop_order", null, "shop_payment",
                        "shop_payment.order_id = shop_order.order_id", List.of(), true, null, true),
                columnValues("dbo.shop_order", "order_status", "설명", "예약 키와 같은 코드")));

        assertThat(result.omittedCount()).isZero();
        assertThat(result.markdown()).isEqualTo("""
                # 업무 규칙

                ## 용어: 휴면 회원
                - 테이블: shop_member
                - 조건: member_id > 0
                - 컬럼: member_status
                - 값: D = 휴면
                - 값: S
                - 별칭: 잠든 회원, 미접속 회원
                - 설명: 1년 이상 미접속
                - 사용: 아니오

                ## 기본 조건: shop_order
                - 조건: deleted_yn = 'N'

                ## 기간 기준: shop_order
                - 컬럼: ordered_at

                ## 함께 쓰는 테이블: shop_order -> shop_payment
                - 조인: shop_payment.order_id = shop_order.order_id
                - 자동 포함: 예

                ## 값 목록: dbo.shop_order.order_status
                - `설명`: 예약 키와 같은 코드
                """);
    }

    static Stream<BusinessRuleResponse> unrepresentable() {
        return Stream.of(
                columnValues("shop_order", "order_status", "A:B", null),
                columnValues("shop_order", "order_status", "`C1`", "백틱 코드"),
                columnValues("shop_order", "order.status", "C1", null),
                columnValues("shop_order\n## 용어: 끼어든 절", "order_status", "C1", null),
                termValue("A=B", "등호 코드"),
                termValue("`D`", null),
                filter("`deleted_flag`"));
    }

    @ParameterizedTest
    @MethodSource("unrepresentable")
    @DisplayName("다시 읽으면 달라지는 규칙은 절 대신 규칙 ID 주석만 남긴다")
    void omitsUnrepresentable(BusinessRuleResponse rule) {
        WriteResult result = BusinessRuleMarkdownWriter.write(List.of(rule));

        assertThat(result.omittedCount()).isEqualTo(1);
        assertThat(result.markdown()).contains("<!-- 내보내지 못한 규칙: 규칙 ID 7 (").doesNotContain("\n## ");
        assertThat(BusinessRuleMarkdownParser.parse(result.markdown()))
                .isEqualTo(new BusinessRuleMarkdownParser.ParseResult(List.of(), List.of(), 0));
    }
}
