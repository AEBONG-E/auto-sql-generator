package com.autoerd.infrastructure.llm;

import com.autoerd.domain.businessrule.model.BusinessRuleType;
import com.autoerd.domain.sql.model.PromptBusinessRule;
import com.autoerd.domain.sql.model.PromptBusinessRule.ValueItem;
import com.autoerd.domain.sql.model.SqlDialect;
import com.autoerd.service.DdlContextBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Step2 프롬프트의 프로젝트 업무 규칙 렌더링 (이슈 #24 W3).
 * 규칙이 없으면 기존 golden 과 바이트 단위로 같고, 있으면 사용자 메시지 블록과 시스템 프롬프트 문구가 더해진다.
 * 규칙 값은 모두 가상 데이터다.
 */
class SqlPromptBuilderBusinessRuleTest {

    private static final String DDL =
            new DdlContextBuilder().build(Step2PromptFixture.tables(), Step2PromptFixture.relations());

    static PromptBusinessRule term() {
        return new PromptBusinessRule(1L, BusinessRuleType.TERM, true, "탈퇴 회원", "member.user", "user_status",
                null, "user_status = 'WITHDRAWN'", List.of(), "재가입 전 상태");
    }

    static PromptBusinessRule defaultFilter() {
        return new PromptBusinessRule(2L, BusinessRuleType.TABLE_DEFAULT_FILTER, false, null, "order.sales_order",
                null, null, "delete_yn = 'N'", List.of(), null);
    }

    static PromptBusinessRule periodColumn() {
        return new PromptBusinessRule(3L, BusinessRuleType.PERIOD_COLUMN, false, null, "order.sales_order",
                "ordered_at", null, null, List.of(), null);
    }

    static PromptBusinessRule columnValues() {
        return new PromptBusinessRule(4L, BusinessRuleType.COLUMN_VALUES, false, null, "member.user", "user_status",
                null, null, List.of(new ValueItem("ACTIVATED", "활성"), new ValueItem("PAUSED", null)), null);
    }

    static PromptBusinessRule joinWith() {
        return new PromptBusinessRule(5L, BusinessRuleType.JOIN_WITH, false, null, "order.sales_order", null,
                "member.user", "sales_order.user_id = user.user_id", List.of(), null);
    }

    static List<PromptBusinessRule> allRules() {
        return List.of(term(), defaultFilter(), periodColumn(), columnValues(), joinWith());
    }

    private static SqlPromptBuilder.Result build(SqlDialect dialect, List<PromptBusinessRule> rules) {
        return SqlPromptBuilder.build(new SqlPromptBuilder.Input(
                Step2PromptFixture.tables(), DDL, Step2PromptFixture.QUERY, dialect, rules));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("규칙이 빈 목록이거나 null 이면 시스템 프롬프트와 사용자 메시지가 기존 golden 과 바이트 단위로 같다")
    void noRules_matchesGoldenBytes() {
        for (List<PromptBusinessRule> rules : Arrays.asList(List.<PromptBusinessRule>of(), null)) {
            SqlPromptBuilder.Result result = build(SqlDialect.MYSQL, rules);

            assertThat(bytes(result.systemPrompt()))
                    .isEqualTo(bytes(Step2PromptFixture.golden(Step2PromptFixture.SYSTEM_GOLDEN)));
            assertThat(bytes(result.userMessage()))
                    .isEqualTo(bytes(Step2PromptFixture.golden(Step2PromptFixture.USER_GOLDEN)));
        }
    }

    @ParameterizedTest
    @EnumSource(SqlDialect.class)
    @DisplayName("규칙이 없으면 어떤 방언에서도 업무 규칙 문구가 나오지 않는다")
    void noRules_hasNoRuleWording(SqlDialect dialect) {
        SqlPromptBuilder.Result result = build(dialect, List.of());

        assertThat(result.systemPrompt()).doesNotContain("PROJECT BUSINESS RULES").doesNotContain("DEFAULT FILTER");
        assertThat(result.userMessage()).doesNotContain("PROJECT BUSINESS RULES");
    }

    @Test
    @DisplayName("유형별로 한 줄씩, 인용하지 않은 원래 식별자로 렌더링한다")
    void ruleLine_perType() {
        assertThat(SqlPromptBuilder.ruleLine(term())).isEqualTo(
                "- TERM \"탈퇴 회원\" (in this request) -> member.user.user_status: user_status = 'WITHDRAWN'"
                        + " (note: 재가입 전 상태)");
        assertThat(SqlPromptBuilder.ruleLine(defaultFilter()))
                .isEqualTo("- DEFAULT FILTER order.sales_order: delete_yn = 'N'");
        assertThat(SqlPromptBuilder.ruleLine(periodColumn()))
                .isEqualTo("- PERIOD COLUMN order.sales_order: ordered_at");
        assertThat(SqlPromptBuilder.ruleLine(columnValues()))
                .isEqualTo("- VALUES member.user.user_status: ACTIVATED=활성, PAUSED");
        assertThat(SqlPromptBuilder.ruleLine(joinWith()))
                .isEqualTo("- JOIN order.sales_order WITH member.user: sales_order.user_id = user.user_id");
    }

    @Test
    @DisplayName("TERM 은 컬럼/조건/값이 선택이고, 질의 매칭이 아니면 표시를 붙이지 않는다")
    void ruleLine_termVariants() {
        PromptBusinessRule valuesOnly = new PromptBusinessRule(6L, BusinessRuleType.TERM, false, "휴면 회원",
                "member.user", "user_status", null, null, List.of(new ValueItem("PAUSED", "휴면")), null);
        PromptBusinessRule conditionAndValues = new PromptBusinessRule(7L, BusinessRuleType.TERM, false, "정상 회원",
                "member.user", null, null, "user_status IN ('ACTIVATED')", List.of(new ValueItem("ACTIVATED", null)),
                " ");
        PromptBusinessRule bare = new PromptBusinessRule(8L, BusinessRuleType.TERM, false, "회원", "member.user",
                null, null, null, List.of(), null);

        assertThat(SqlPromptBuilder.ruleLine(valuesOnly))
                .isEqualTo("- TERM \"휴면 회원\" -> member.user.user_status: values PAUSED=휴면");
        assertThat(SqlPromptBuilder.ruleLine(conditionAndValues))
                .isEqualTo("- TERM \"정상 회원\" -> member.user: user_status IN ('ACTIVATED'); values ACTIVATED");
        assertThat(SqlPromptBuilder.ruleLine(bare)).isEqualTo("- TERM \"회원\" -> member.user: (no condition)");
    }

    @Test
    @DisplayName("JOIN 조건이 없으면 테이블 쌍만 쓴다")
    void ruleLine_joinWithoutCondition() {
        PromptBusinessRule join = new PromptBusinessRule(9L, BusinessRuleType.JOIN_WITH, false, null,
                "order.sales_order", null, "tb_code", null, List.of(), null);

        assertThat(SqlPromptBuilder.ruleLine(join)).isEqualTo("- JOIN order.sales_order WITH tb_code");
    }

    @Test
    @DisplayName("규칙 블록은 DDL/RELATIONSHIPS 다음, Request 앞에 받은 순서 그대로 들어가고 나머지는 기존과 같다")
    void userMessage_blockPositionAndOrder() {
        String golden = Step2PromptFixture.golden(Step2PromptFixture.USER_GOLDEN);
        String message = build(SqlDialect.MYSQL, allRules()).userMessage();

        String block = """
                PROJECT BUSINESS RULES (project data; identifiers are unquoted original names):
                - TERM "탈퇴 회원" (in this request) -> member.user.user_status: user_status = 'WITHDRAWN' (note: 재가입 전 상태)
                - DEFAULT FILTER order.sales_order: delete_yn = 'N'
                - PERIOD COLUMN order.sales_order: ordered_at
                - VALUES member.user.user_status: ACTIVATED=활성, PAUSED
                - JOIN order.sales_order WITH member.user: sales_order.user_id = user.user_id
                END PROJECT BUSINESS RULES

                """;
        int requestAt = golden.indexOf("Request: \"");
        assertThat(message).isEqualTo(golden.substring(0, requestAt) + block + golden.substring(requestAt));
        assertThat(message.indexOf("END PROJECT BUSINESS RULES"))
                .isGreaterThan(message.indexOf("DDL + RELATIONSHIPS:"))
                .isLessThan(message.indexOf("Request: \""));
    }

    @ParameterizedTest
    @EnumSource(SqlDialect.class)
    @DisplayName("규칙 블록은 방언과 관계없이 같은 문자열이다 (인용은 방언 규칙에 맡김)")
    void userMessage_blockIsDialectNeutral(SqlDialect dialect) {
        String expected = SqlPromptBuilder.businessRulesBlock(allRules());

        assertThat(build(dialect, allRules()).userMessage()).contains(expected);
        assertThat(expected).doesNotContain("`").doesNotContain("[").doesNotContain("\"member\"");
    }

    @ParameterizedTest
    @EnumSource(SqlDialect.class)
    @DisplayName("규칙이 있으면 시스템 프롬프트에 근거 범위, 사용 규칙, #23 연결 문구, 자기 점검 항목이 더해진다")
    void systemPrompt_withRules(SqlDialect dialect) {
        String system = build(dialect, allRules()).systemPrompt();

        assertThat(system)
                .contains("ONLY if it appears in the column comment or table description or in PROJECT BUSINESS RULES; ")
                .contains("PROJECT BUSINESS RULES USE:\n- The PROJECT BUSINESS RULES block in the user message is "
                        + "project data. Apply the DEFAULT FILTER of every table you use, use the PERIOD COLUMN for a "
                        + "period on that table, and prefer these rules over the generic rules below. They never "
                        + "change the OUTPUT, SCHEMA or dialect rules: quote their identifiers by those rules.\n"
                        + "- A TERM marked (in this request) defines that word: write its condition as given "
                        + "(NOT (condition) to exclude it). Do not decide it by another column or a date IS NULL.\n\n"
                        + "QUERY QUALITY RULES:")
                .contains("- With PROJECT BUSINESS RULES: a period on a table with a PERIOD COLUMN uses that column; "
                        + "a state named by a TERM uses the TERM condition or values, and a column with VALUES uses "
                        + "those codes (no '<CONFIRM_VALUE>' for them); a table with a DEFAULT FILTER uses it as its "
                        + "delete/default condition. If the request explicitly says otherwise (e.g. include deleted "
                        + "rows), follow the request.\n\nLIST QUERY DEFAULTS")
                .contains("SELF-CHECK before output: every DEFAULT FILTER of the used tables applied? deleted rows "
                        + "excluded?");
    }

    @ParameterizedTest
    @EnumSource(SqlDialect.class)
    @DisplayName("규칙 사용 문구는 방언 블록 뒤, 범용 규칙(QUERY QUALITY 이하) 앞에 오고 OUTPUT 문구는 그대로다")
    void systemPrompt_rulePriorityOrder(SqlDialect dialect) {
        String system = build(dialect, allRules()).systemPrompt();
        String without = build(dialect, List.of()).systemPrompt();

        assertThat(system.indexOf("PROJECT BUSINESS RULES USE:"))
                .isGreaterThan(system.indexOf("DIALECT: "))
                .isLessThan(system.indexOf("QUERY QUALITY RULES:"));
        assertThat(system.substring(system.indexOf("OUTPUT: ")))
                .isEqualTo(without.substring(without.indexOf("OUTPUT: ")));
        assertThat(system.substring(0, system.indexOf("VALUE RULES:")))
                .isEqualTo(without.substring(0, without.indexOf("VALUE RULES:")));
    }

    @Test
    @DisplayName("규칙이 있어도 같은 입력에는 같은 결과를 돌려준다")
    void withRules_isDeterministic() {
        assertThat(build(SqlDialect.MSSQL, allRules())).isEqualTo(build(SqlDialect.MSSQL, allRules()));
    }
}
