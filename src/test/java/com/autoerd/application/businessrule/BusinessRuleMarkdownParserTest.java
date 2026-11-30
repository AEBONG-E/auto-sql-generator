package com.autoerd.application.businessrule;

import com.autoerd.application.businessrule.BusinessRuleMarkdownParser.FieldLine;
import com.autoerd.application.businessrule.BusinessRuleMarkdownParser.ImportError;
import com.autoerd.application.businessrule.BusinessRuleMarkdownParser.ParseResult;
import com.autoerd.application.businessrule.BusinessRuleMarkdownParser.ParsedRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 이슈 #36 W1: Markdown 업무 규칙 파서 (설계 1절, 2.3, 2.5, 6.2 단위 표). Spring 없이 실행한다.
 * 예시의 테이블/컬럼/값은 모두 가상 데이터다.
 */
class BusinessRuleMarkdownParserTest {

    private static ParseResult parse(String... lines) {
        return BusinessRuleMarkdownParser.parse(String.join("\n", lines));
    }

    private static ParsedRule single(ParseResult result) {
        assertThat(result.errors()).isEmpty();
        assertThat(result.rules()).hasSize(1);
        return result.rules().get(0);
    }

    private static ImportError singleError(ParseResult result) {
        assertThat(result.errors()).hasSize(1);
        return result.errors().get(0);
    }

    @Test
    @DisplayName("예시 파일 import-template.md 는 규칙 6건, 오류 0건이고 필드가 대응표대로 채워진다")
    void template_parsesSixRules() throws IOException {
        String content;
        try (InputStream in = getClass().getResourceAsStream("/business-rules/import-template.md")) {
            assertThat(in).as("양식 예시 파일").isNotNull();
            content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        ParseResult result = BusinessRuleMarkdownParser.parse(content);

        assertThat(result.errors()).isEmpty();
        assertThat(result.rules()).hasSize(6);
        List<BusinessRuleRequest> requests = result.rules().stream().map(ParsedRule::request).toList();

        assertThat(requests.get(0)).isEqualTo(new BusinessRuleRequest("TERM", "취소 주문", "취소된 주문, 주문 취소",
                "shop_order", null, null, "order_status IN ('C1', 'C2')", List.of(), null, null, null));
        assertThat(requests.get(1)).isEqualTo(new BusinessRuleRequest("TERM", "휴면 회원", null,
                "shop_member", "member_status", null, null, List.of(new BusinessRuleValueItem("D", "휴면")),
                null, "1년 이상 접속하지 않은 회원", null));
        assertThat(requests.get(2)).isEqualTo(new BusinessRuleRequest("TABLE_DEFAULT_FILTER", null, null,
                "shop_order", null, null, "deleted_yn = 'N'", List.of(), null, null, null));
        assertThat(requests.get(3)).isEqualTo(new BusinessRuleRequest("PERIOD_COLUMN", null, null,
                "shop_order", "ordered_at", null, null, List.of(), null, null, null));
        assertThat(requests.get(4)).isEqualTo(new BusinessRuleRequest("JOIN_WITH", null, null,
                "shop_order", null, "shop_payment", "shop_payment.order_id = shop_order.order_id", List.of(),
                true, null, null));
        assertThat(requests.get(5)).isEqualTo(new BusinessRuleRequest("COLUMN_VALUES", null, null,
                "shop_order", "order_status", null, null,
                List.of(new BusinessRuleValueItem("C1", "고객 취소"), new BusinessRuleValueItem("C2", "관리자 취소")),
                null, null, null));
        assertThat(result.rules()).extracting(ParsedRule::headingText).containsExactly(
                "용어: 취소 주문", "용어: 휴면 회원", "기본 조건: shop_order", "기간 기준: shop_order",
                "함께 쓰는 테이블: shop_order -> shop_payment", "값 목록: shop_order.order_status");
    }

    @Test
    @DisplayName("예시 파일에서 만든 요청은 기존 BusinessRuleValidator 를 수정 없이 통과한다")
    void template_passesExistingValidator() throws IOException {
        String content;
        try (InputStream in = getClass().getResourceAsStream("/business-rules/import-template.md")) {
            assertThat(in).isNotNull();
            content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        List<BusinessRuleDraft> drafts = BusinessRuleMarkdownParser.parse(content).rules().stream()
                .map(rule -> BusinessRuleValidator.validate(rule.request()))
                .toList();

        assertThat(drafts).hasSize(6);
    }

    @Test
    @DisplayName("용어 절 최소 형태와 필드별 행 번호")
    void term_minimal() {
        ParsedRule rule = single(parse(
                "## 용어: 취소 주문",
                "- 테이블: shop_order",
                "- 조건: order_status = 'C1'"));

        assertThat(rule.line()).isEqualTo(1);
        assertThat(rule.request()).isEqualTo(new BusinessRuleRequest("TERM", "취소 주문", null, "shop_order",
                null, null, "order_status = 'C1'", List.of(), null, null, null));
        assertThat(rule.fieldLines().get("term")).isEqualTo(new FieldLine(1, null));
        assertThat(rule.fieldLines().get("tableName")).isEqualTo(new FieldLine(2, "테이블"));
        assertThat(rule.fieldLines().get("conditionText")).isEqualTo(new FieldLine(3, "조건"));
    }

    @Test
    @DisplayName("기본 조건 절 최소 형태")
    void tableDefaultFilter_minimal() {
        ParsedRule rule = single(parse("## 기본 조건: shop_order", "- 조건: deleted_yn = 'N'"));

        assertThat(rule.request()).isEqualTo(new BusinessRuleRequest("TABLE_DEFAULT_FILTER", null, null,
                "shop_order", null, null, "deleted_yn = 'N'", List.of(), null, null, null));
        assertThat(rule.fieldLines().get("tableName")).isEqualTo(new FieldLine(1, null));
    }

    @Test
    @DisplayName("기간 기준 절 최소 형태")
    void periodColumn_minimal() {
        ParsedRule rule = single(parse("## 기간 기준: shop_order", "- 컬럼: ordered_at"));

        assertThat(rule.request()).isEqualTo(new BusinessRuleRequest("PERIOD_COLUMN", null, null,
                "shop_order", "ordered_at", null, null, List.of(), null, null, null));
        assertThat(rule.fieldLines().get("columnName")).isEqualTo(new FieldLine(2, "컬럼"));
    }

    @Test
    @DisplayName("함께 쓰는 테이블 절은 키 없이도 등록되고, 사용/자동 포함 예/아니오를 읽는다")
    void joinWith_minimalAndFlags() {
        ParsedRule minimal = single(parse("## 함께 쓰는 테이블: shop_order -> shop_payment"));
        assertThat(minimal.request()).isEqualTo(new BusinessRuleRequest("JOIN_WITH", null, null,
                "shop_order", null, "shop_payment", null, List.of(), null, null, null));
        assertThat(minimal.fieldLines().get("relatedTableName")).isEqualTo(new FieldLine(1, null));

        ParsedRule flags = single(parse(
                "## 함께 쓰는 테이블: shop_order->shop_payment",
                "- 자동 포함: Y",
                "- 사용: 아니오"));
        assertThat(flags.request().tableName()).isEqualTo("shop_order");
        assertThat(flags.request().relatedTableName()).isEqualTo("shop_payment");
        assertThat(flags.request().autoInclude()).isTrue();
        assertThat(flags.request().enabled()).isFalse();
        assertThat(flags.fieldLines().get("autoInclude")).isEqualTo(new FieldLine(2, "자동 포함"));
        assertThat(flags.fieldLines().get("enabled")).isEqualTo(new FieldLine(3, "사용"));
    }

    @Test
    @DisplayName("값 목록 절: 마지막 점에서 테이블/컬럼을 나누고, 의미 없는 코드와 설명/사용 예약 키를 읽는다")
    void columnValues_minimal() {
        ParsedRule rule = single(parse(
                "## 값 목록: dbo.shop_order.order_status",
                "- C1: 고객 취소",
                "- C9",
                "- 설명: 주문 상태 코드",
                "- 사용: false"));

        assertThat(rule.request()).isEqualTo(new BusinessRuleRequest("COLUMN_VALUES", null, null,
                "dbo.shop_order", "order_status", null, null,
                List.of(new BusinessRuleValueItem("C1", "고객 취소"), new BusinessRuleValueItem("C9", null)),
                null, "주문 상태 코드", false));
        // 값 목록 코드 행에는 양식 키가 없으므로 key 는 null 이다 (QA N1)
        assertThat(rule.fieldLines().get("valueItems[0]")).isEqualTo(new FieldLine(2, null));
        assertThat(rule.fieldLines().get("valueItems[1]")).isEqualTo(new FieldLine(3, null));
        assertThat(rule.fieldLines().get("description")).isEqualTo(new FieldLine(4, "설명"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"테이블 기본 조건", "TABLE_DEFAULT_FILTER", "table_default_filter", "  기본 조건 "})
    @DisplayName("유형 별칭: 화면 이름과 enum 이름(대소문자 무시)을 같은 유형으로 읽는다")
    void typeAliases_tableDefaultFilter(String typeName) {
        ParsedRule rule = single(parse("## " + typeName + ": shop_order", "- 조건: deleted_yn = 'N'"));

        assertThat(rule.request().ruleType()).isEqualTo("TABLE_DEFAULT_FILTER");
    }

    @ParameterizedTest
    @ValueSource(strings = {"용어", "TERM", "term", "Term"})
    @DisplayName("유형 별칭: 용어")
    void typeAliases_term(String typeName) {
        ParsedRule rule = single(parse("## " + typeName + ": 취소 주문", "- 테이블: shop_order", "- 조건: a = 1"));

        assertThat(rule.request().ruleType()).isEqualTo("TERM");
    }

    @Test
    @DisplayName("유형 별칭: 기간 기준 컬럼, 컬럼 값 목록, enum 소문자")
    void typeAliases_longNames() {
        assertThat(single(parse("## 기간 기준 컬럼: shop_order", "- 컬럼: ordered_at")).request().ruleType())
                .isEqualTo("PERIOD_COLUMN");
        assertThat(single(parse("## 컬럼 값 목록: shop_order.order_status", "- C1")).request().ruleType())
                .isEqualTo("COLUMN_VALUES");
        assertThat(single(parse("## join_with: shop_order -> shop_payment")).request().ruleType())
                .isEqualTo("JOIN_WITH");
    }

    @Test
    @DisplayName("BOM 과 \\r\\n 줄바꿈: 정상 해석, 행 번호 일치")
    void bomAndCrlf() {
        ParseResult result = BusinessRuleMarkdownParser.parse(
                "﻿# 제목\r\n\r\n## 기간 기준: shop_order\r\n- 컬럼: ordered_at\r\n- 모름: x\r\n");

        assertThat(result.rules()).isEmpty();
        assertThat(singleError(result).line()).isEqualTo(5);

        ParsedRule ok = single(BusinessRuleMarkdownParser.parse(
                "﻿## 기간 기준: shop_order\r\n- 컬럼: ordered_at\r\n"));
        assertThat(ok.line()).isEqualTo(1);
        assertThat(ok.fieldLines().get("columnName")).isEqualTo(new FieldLine(2, "컬럼"));
    }

    @Test
    @DisplayName("\\r 줄바꿈: 정상 해석, 행 번호 일치")
    void crOnly() {
        ParsedRule rule = single(BusinessRuleMarkdownParser.parse(
                "# 제목\r\r## 기간 기준: shop_order\r- 컬럼: ordered_at"));

        assertThat(rule.line()).isEqualTo(3);
        assertThat(rule.fieldLines().get("columnName")).isEqualTo(new FieldLine(4, "컬럼"));
    }

    @Test
    @DisplayName("여러 줄 HTML 주석, 코드 펜스, 빈 줄, 첫 절 이전 문장은 무시한다")
    void ignoredLines() {
        ParseResult result = parse(
                "# 업무 규칙",
                "첫 절 이전의 설명 문장은 무시한다.",
                "<!-- 여러 줄 주석",
                "## 용어: 주석 안 제목",
                "- 모름: 주석 안 항목",
                "-->",
                "",
                "## 기본 조건: shop_order",
                "",
                "<!-- 한 줄 주석 -->",
                "```",
                "## 용어: 펜스 안 제목",
                "펜스 안 일반 문장",
                "```",
                "- 조건: deleted_yn = 'N'",
                "");

        ParsedRule rule = single(result);
        assertThat(rule.line()).isEqualTo(8);
        assertThat(rule.request().conditionText()).isEqualTo("deleted_yn = 'N'");
        assertThat(rule.fieldLines().get("conditionText")).isEqualTo(new FieldLine(15, "조건"));
    }

    @Test
    @DisplayName("알 수 없는 유형 이름은 제목 행 오류이고 그 절의 나머지 행은 오류가 없다. 다음 절은 정상 해석한다")
    void unknownType() {
        ParseResult result = parse(
                "## 규칙: shop_order",
                "- 모름: x",
                "일반 문장",
                "## 기간 기준: shop_order",
                "- 컬럼: ordered_at");

        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(1);
        assertThat(error.heading()).isEqualTo("규칙: shop_order");
        assertThat(error.message()).contains("규칙");
        assertThat(result.rules()).hasSize(1);
        assertThat(result.rules().get(0).line()).isEqualTo(4);
    }

    @Test
    @DisplayName("콜론 없는 제목은 제목 행 오류")
    void headingWithoutColon() {
        ParseResult result = parse("## 기본 조건 shop_order", "- 조건: a = 1");

        assertThat(singleError(result).line()).isEqualTo(1);
        assertThat(result.rules()).isEmpty();
    }

    @Test
    @DisplayName("대상 없는 제목 (## 용어:) 은 제목 행 오류")
    void headingWithoutTarget() {
        ParseResult result = parse("## 용어:", "- 테이블: shop_order", "- 조건: a = 1");

        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(1);
        assertThat(error.heading()).isEqualTo("용어:");
        assertThat(result.rules()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"shop_order shop_payment", "shop_order ->", "-> shop_payment",
            "shop_order -> shop_payment -> shop_member"})
    @DisplayName("함께 쓰는 테이블 제목에 -> 로 나눈 두 테이블이 없으면 제목 행 오류")
    void joinWithoutArrow(String target) {
        ParseResult result = parse("## 함께 쓰는 테이블: " + target, "- 자동 포함: 예");

        assertThat(singleError(result).line()).isEqualTo(1);
        assertThat(result.rules()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"shop_order", "shop_order.", ".order_status"})
    @DisplayName("값 목록 제목에 . 로 나눈 테이블과 컬럼이 없으면 제목 행 오류")
    void columnValuesWithoutDot(String target) {
        ParseResult result = parse("## 값 목록: " + target, "- C1: 고객 취소");

        assertThat(singleError(result).line()).isEqualTo(1);
        assertThat(result.rules()).isEmpty();
    }

    @Test
    @DisplayName("허용되지 않은 키는 그 행 오류이고, 오류가 있는 절은 규칙으로 내보내지 않는다")
    void unknownKey() {
        ParseResult result = parse("## 기본 조건: shop_order", "- 조건: a = 1", "- 컬럼: ordered_at");

        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(3);
        assertThat(error.key()).isEqualTo("컬럼");
        assertThat(error.heading()).isEqualTo("기본 조건: shop_order");
        assertThat(error.message()).isEqualTo("이 유형에서 쓸 수 없는 키입니다: 컬럼");
        assertThat(result.rules()).isEmpty();
    }

    @Test
    @DisplayName("같은 키가 두 번 나오면 두 번째 행 오류")
    void duplicateKey() {
        ParseResult result = parse("## 기본 조건: shop_order", "- 조건: a = 1", "- 조건: b = 2");

        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(3);
        assertThat(error.key()).isEqualTo("조건");
        assertThat(error.message()).isEqualTo("같은 키가 이미 있습니다: 조건 (2행)");
        assertThat(result.rules()).isEmpty();
    }

    @Test
    @DisplayName("절 안 일반 문장, 들여쓴 하위 목록, ### 제목은 그 행 오류")
    void unsupportedLinesInSection() {
        ImportError plain = singleError(parse("## 기본 조건: shop_order", "- 조건: a = 1", "목록 기호를 빠뜨린 문장"));
        assertThat(plain.line()).isEqualTo(3);
        assertThat(plain.heading()).isEqualTo("기본 조건: shop_order");
        assertThat(plain.message()).isEqualTo("목록(- 키: 값) 형식이 아닙니다");

        ImportError indented = singleError(parse("## 기본 조건: shop_order", "- 조건: a = 1", "  - 설명: 하위"));
        assertThat(indented.line()).isEqualTo(3);
        assertThat(indented.message()).isEqualTo("들여쓴 행(하위 목록, 여러 줄 값)은 지원하지 않습니다");

        ParseResult level3 = parse("## 기본 조건: shop_order", "- 조건: a = 1", "### 하위 제목");
        assertThat(singleError(level3).line()).isEqualTo(3);
        assertThat(singleError(level3).message()).isEqualTo("### 이하 제목은 지원하지 않습니다");
        assertThat(level3.rules()).isEmpty();
    }

    @Test
    @DisplayName("절 하나에 오류가 여러 개면 처음 하나만 남긴다 (QA R1, 설계 3.4)")
    void firstErrorPerSection() {
        ParseResult result = parse(
                "## 기본 조건: shop_order",
                "- 조건: a = 1",
                "목록 기호를 빠뜨린 문장",
                "  - 설명: 들여쓴 하위 목록",
                "### 하위 제목",
                "- 컬럼: x");

        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(3);
        assertThat(result.sectionCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 제목 절이 반복되어도 절마다 첫 오류 하나씩 남기고 절 수를 센다 (QA R1)")
    void repeatedHeadingSections() {
        ParseResult result = parse(
                "## 기본 조건: shop_order",
                "- 컬럼: a",
                "## 기본 조건: shop_order",
                "- 컬럼: b",
                "- 별칭: c",
                "## 기본 조건: shop_order",
                "- 조건: deleted_yn = 'N'");

        assertThat(result.sectionCount()).isEqualTo(3);
        assertThat(result.errors()).extracting(ImportError::line).containsExactly(2, 4);
        assertThat(result.errors()).extracting(ImportError::message)
                .containsExactly("이 유형에서 쓸 수 없는 키입니다: 컬럼", "이 유형에서 쓸 수 없는 키입니다: 컬럼");
        assertThat(result.rules()).extracting(ParsedRule::line).containsExactly(6);
    }

    @Test
    @DisplayName("절 수는 오류가 난 절과 알 수 없는 유형 절도 센다. 절이 없으면 0")
    void sectionCount() {
        assertThat(parse("## 규칙: x", "## 기간 기준: shop_order", "- 컬럼: ordered_at", "## 용어:").sectionCount())
                .isEqualTo(3);
        assertThat(parse("# 제목", "문장", "- 조건: a").sectionCount()).isZero();
        assertThat(BusinessRuleMarkdownParser.parse(null).sectionCount()).isZero();
    }

    @Test
    @DisplayName("닫히지 않은 코드 펜스는 연 행 오류이고 그 뒤 절이 조용히 사라지지 않는다 (QA R2)")
    void unclosedFence() {
        ParseResult result = parse(
                "## 기간 기준: shop_order",
                "- 컬럼: ordered_at",
                "```",
                "## 기본 조건: shop_order",
                "- 조건: a = 1");

        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(3);
        assertThat(error.heading()).isEqualTo("기간 기준: shop_order");
        assertThat(error.message()).isEqualTo("코드 펜스(```)가 닫히지 않았습니다. 이 행 뒤의 내용은 해석하지 않았습니다");
        assertThat(result.rules()).isEmpty();
    }

    @Test
    @DisplayName("닫히지 않은 HTML 주석은 연 행 오류. 첫 절 이전이면 heading 은 null (QA R2)")
    void unclosedComment() {
        ParseResult result = parse("# 제목", "<!-- 설명", "## 기간 기준: shop_order", "- 컬럼: ordered_at");

        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(2);
        assertThat(error.heading()).isNull();
        assertThat(error.message()).isEqualTo("HTML 주석(<!--)이 닫히지 않았습니다. 이 행 뒤의 내용은 해석하지 않았습니다");
        assertThat(result.rules()).isEmpty();
        assertThat(result.sectionCount()).isZero();
    }

    @Test
    @DisplayName("절에 이미 오류가 있어도 닫히지 않은 펜스 오류는 남긴다 (QA R2)")
    void unclosedFenceAfterSectionError() {
        ParseResult result = parse("## 기본 조건: shop_order", "- 컬럼: x", "```", "## 용어: 취소 주문");

        assertThat(result.errors()).extracting(ImportError::line).containsExactly(2, 3);
    }

    @Test
    @DisplayName("주석 안 4000자 초과 행이 --> 로 끝나면 주석을 닫고 오류를 내지 않는다 (QA R3)")
    void longLineClosingComment() {
        ParseResult result = parse(
                "<!--",
                "a".repeat(BusinessRuleMarkdownParser.MAX_LINE_LENGTH + 1) + "-->",
                "## 기간 기준: shop_order",
                "- 컬럼: ordered_at");

        assertThat(single(result).line()).isEqualTo(3);
    }

    @Test
    @DisplayName("펜스 안과 주석 안의 4000자 초과 행은 무시한다 (QA R3)")
    void longLineInsideFenceOrComment() {
        String longLine = "a".repeat(BusinessRuleMarkdownParser.MAX_LINE_LENGTH + 1);
        ParseResult result = parse(
                "## 기본 조건: shop_order",
                "```",
                longLine,
                "```",
                "<!--",
                longLine,
                "-->",
                "- 조건: a = 1");

        assertThat(single(result).request().conditionText()).isEqualTo("a = 1");
    }

    @Test
    @DisplayName("4000자 초과 절 제목 행은 새 절을 열고 그 절 오류로 남긴다. 앞 절 규칙과 다음 행은 영향받지 않는다 (QA R3)")
    void longHeadingOpensNewSection() {
        String heading = "## 기본 조건: " + "t".repeat(BusinessRuleMarkdownParser.MAX_LINE_LENGTH);
        ParseResult result = parse(
                "## 기간 기준: shop_order",
                "- 컬럼: ordered_at",
                heading,
                "- 조건: a = 1",
                "## 기본 조건: shop_order",
                "- 조건: deleted_yn = 'N'");

        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(3);
        assertThat(error.message()).isEqualTo("한 줄은 4000자를 넘을 수 없습니다");
        assertThat(error.heading()).startsWith("기본 조건: ttt").endsWith("...").hasSizeLessThan(110);
        assertThat(result.rules()).extracting(ParsedRule::line).containsExactly(1, 5);
        assertThat(result.sectionCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("공백으로 4000자를 넘긴 짧은 절 제목은 잘라 내지 않고 그대로 heading 으로 남긴다 (QA B1)")
    void longHeadingPaddedWithSpaces() {
        ParseResult result = parse(
                "## 기본 조건: t" + " ".repeat(BusinessRuleMarkdownParser.MAX_LINE_LENGTH),
                "- 조건: a = 1",
                "## 기간 기준: shop_order",
                "- 컬럼: ordered_at");

        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(1);
        assertThat(error.heading()).isEqualTo("기본 조건: t");
        assertThat(error.message()).isEqualTo("한 줄은 4000자를 넘을 수 없습니다");
        assertThat(result.rules()).extracting(ParsedRule::line).containsExactly(3);
    }

    @Test
    @DisplayName("공백 제외 정확히 100자인 긴 절 제목은 '...' 을 붙이지 않는다 (QA B1 경계)")
    void longHeadingExactlyEchoLength() {
        String heading = "기본 조건: " + "t".repeat(100 - "기본 조건: ".length());
        assertThat(heading).hasSize(100);

        ImportError error = singleError(parse("## " + heading + " ".repeat(BusinessRuleMarkdownParser.MAX_LINE_LENGTH)));

        assertThat(error.heading()).isEqualTo(heading);
    }

    @Test
    @DisplayName("알 수 없는 유형 절 안의 ### 와 4000자 초과 행도 오류를 내지 않는다 (QA R4)")
    void unknownTypeSkipsLevel3AndLongLines() {
        ParseResult result = parse(
                "## 규칙: t",
                "### h",
                "a".repeat(BusinessRuleMarkdownParser.MAX_LINE_LENGTH + 1),
                "## 기간 기준: shop_order",
                "- 컬럼: ordered_at");

        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(1);
        assertThat(error.message()).isEqualTo("알 수 없는 규칙 유형입니다: 규칙");
        assertThat(result.rules()).extracting(ParsedRule::line).containsExactly(4);
    }

    @Test
    @DisplayName("첫 절 이전의 ### 제목도 그 행 오류")
    void level3HeadingOutsideSection() {
        ParseResult result = parse("### 하위 제목", "## 기간 기준: shop_order", "- 컬럼: ordered_at");

        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(1);
        assertThat(error.heading()).isNull();
        assertThat(result.rules()).hasSize(1);
    }

    @Test
    @DisplayName("절 밖 항목행은 그 행 오류")
    void itemOutsideSection() {
        ParseResult result = parse("# 제목", "- 조건: a = 1", "* 테이블: shop_order");

        assertThat(result.errors()).extracting(ImportError::line).containsExactly(2, 3);
        assertThat(result.errors()).allSatisfy(e -> assertThat(e.heading()).isNull());
        assertThat(result.errors()).extracting(ImportError::message)
                .containsOnly("항목행은 '## 유형: 대상' 절 안에 있어야 합니다");
        assertThat(result.rules()).isEmpty();
    }

    @Test
    @DisplayName("콜론 없는 항목행은 그 행 오류 (값 목록 절 제외)")
    void itemWithoutColon() {
        ParseResult result = parse("## 기본 조건: shop_order", "- 조건 a = 1");

        assertThat(singleError(result).line()).isEqualTo(2);
    }

    @Test
    @DisplayName("예/아니오가 아닌 값 (자동 포함: 가끔) 은 그 행 오류")
    void invalidYesNo() {
        ParseResult result = parse("## 함께 쓰는 테이블: shop_order -> shop_payment", "- 자동 포함: 가끔");

        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(2);
        assertThat(error.key()).isEqualTo("자동 포함");
        assertThat(error.message()).isEqualTo("자동 포함 값은 예/아니오 중 하나여야 합니다: 가끔");
    }

    @ParameterizedTest
    @ValueSource(strings = {"예", "true", "TRUE", "Y", "y"})
    @DisplayName("예 값 표기")
    void yesValues(String value) {
        ParsedRule rule = single(parse("## 함께 쓰는 테이블: shop_order -> shop_payment", "- 자동 포함: " + value));

        assertThat(rule.request().autoInclude()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"아니오", "false", "False", "N", "n"})
    @DisplayName("아니오 값 표기")
    void noValues(String value) {
        ParsedRule rule = single(parse("## 함께 쓰는 테이블: shop_order -> shop_payment", "- 자동 포함: " + value));

        assertThat(rule.request().autoInclude()).isFalse();
    }

    @Test
    @DisplayName("백틱 한 쌍으로 감싼 값은 백틱을 벗긴다")
    void backtickWrappedValue() {
        ParsedRule rule = single(parse("## 기본 조건: shop_order", "- 조건: `deleted_yn = 'N'`"));

        assertThat(rule.request().conditionText()).isEqualTo("deleted_yn = 'N'");
    }

    @Test
    @DisplayName("백틱이 값 일부에만 있으면 그대로 둔다")
    void partialBacktickKept() {
        ParsedRule rule = single(parse("## 기본 조건: shop_order", "- 조건: `a` = `b`"));

        assertThat(rule.request().conditionText()).isEqualTo("`a` = `b`");
    }

    @Test
    @DisplayName("값에 콜론이 더 있으면 첫 콜론에서만 나눈다")
    void colonInValue() {
        ParsedRule rule = single(parse("## 기본 조건: shop_order",
                "- 조건: ordered_at >= '2026-01-01 00:00:00'"));

        assertThat(rule.request().conditionText()).isEqualTo("ordered_at >= '2026-01-01 00:00:00'");
    }

    @Test
    @DisplayName("빈 값은 키가 없는 것과 같다")
    void emptyValueIsAbsent() {
        ParsedRule rule = single(parse("## 용어: 취소 주문", "- 테이블: shop_order", "- 조건: a = 1", "- 별칭:",
                "- 설명:   "));

        assertThat(rule.request().termAliases()).isNull();
        assertThat(rule.request().description()).isNull();
        assertThat(rule.fieldLines()).doesNotContainKeys("termAliases", "description");
    }

    @Test
    @DisplayName("4000자 넘는 행은 그 행 오류, 4000자 행은 허용")
    void lineLengthLimit() {
        String ok = "- 조건: " + "a".repeat(BusinessRuleMarkdownParser.MAX_LINE_LENGTH - "- 조건: ".length());
        assertThat(ok).hasSize(BusinessRuleMarkdownParser.MAX_LINE_LENGTH);
        assertThat(single(parse("## 기본 조건: shop_order", ok)).request().conditionText()).hasSize(3994);

        ParseResult result = parse("## 기본 조건: shop_order", ok + "a");
        ImportError error = singleError(result);
        assertThat(error.line()).isEqualTo(2);
        assertThat(error.message()).isEqualTo("한 줄은 4000자를 넘을 수 없습니다");
        assertThat(result.rules()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {3999, 4000, 4001})
    @DisplayName("한 줄 길이 경계: 3999, 4000자는 허용, 4001자는 오류")
    void lineLengthBoundary(int length) {
        String prefix = "- 조건: ";
        String line = prefix + "a".repeat(length - prefix.length());
        assertThat(line).hasSize(length);

        ParseResult result = parse("## 기본 조건: shop_order", line);

        if (length <= BusinessRuleMarkdownParser.MAX_LINE_LENGTH) {
            assertThat(single(result).request().conditionText()).hasSize(length - prefix.length());
        } else {
            assertThat(singleError(result).line()).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("용어 절 값 여러 줄과 코드 = 의미: 파일 순서를 유지하고 행 번호를 기록한다")
    void termValuesKeepOrder() {
        ParsedRule rule = single(parse(
                "## 용어: 휴면 회원",
                "- 테이블: shop_member",
                "- 컬럼: member_status",
                "- 값: D = 휴면",
                "- 값: S",
                "- 값: `X = 탈퇴 = 확정`"));

        assertThat(rule.request().valueItems()).containsExactly(
                new BusinessRuleValueItem("D", "휴면"),
                new BusinessRuleValueItem("S", null),
                new BusinessRuleValueItem("X", "탈퇴 = 확정"));
        assertThat(rule.fieldLines().get("valueItems[0]")).isEqualTo(new FieldLine(4, "값"));
        assertThat(rule.fieldLines().get("valueItems[2]")).isEqualTo(new FieldLine(6, "값"));
    }

    @Test
    @DisplayName("필수 키 누락은 절 제목 행 오류")
    void missingRequiredKeys() {
        ParseResult result = parse(
                "## 용어: 취소 주문",
                "- 조건: a = 1",
                "## 용어: 휴면 회원",
                "- 테이블: shop_member",
                "## 용어: 탈퇴 회원",
                "- 테이블: shop_member",
                "- 값: W",
                "## 기본 조건: shop_order",
                "## 기간 기준: shop_order",
                "## 값 목록: shop_order.order_status",
                "- 설명: 코드 없음");

        assertThat(result.errors()).extracting(ImportError::line).containsExactly(1, 3, 5, 8, 9, 10);
        assertThat(result.errors()).extracting(ImportError::key)
                .containsExactly("테이블", "조건", "컬럼", "조건", "컬럼", null);
        assertThat(result.errors()).extracting(ImportError::message).containsExactly(
                "필수 키가 없습니다: 테이블",
                "용어 절에는 '조건' 또는 '값' 중 하나가 필요합니다",
                "용어 절에 '값' 을 쓰면 '컬럼' 이 필요합니다",
                "필수 키가 없습니다: 조건",
                "필수 키가 없습니다: 컬럼",
                "값 목록 절에는 '- 코드: 의미' 행이 1개 이상 필요합니다");
        assertThat(result.rules()).isEmpty();
    }

    @Test
    @DisplayName("빈 문서와 null 은 규칙 0건, 오류 0건")
    void emptyContent() {
        assertThat(BusinessRuleMarkdownParser.parse("").rules()).isEmpty();
        assertThat(BusinessRuleMarkdownParser.parse(null).errors()).isEmpty();
    }

    @Test
    @DisplayName("결과 목록은 수정할 수 없다")
    void resultIsImmutable() {
        ParseResult result = parse("## 기간 기준: shop_order", "- 컬럼: ordered_at");

        assertThat(result.rules()).isUnmodifiable();
        assertThat(result.errors()).isUnmodifiable();
        assertThat(result.rules().get(0).fieldLines()).isUnmodifiable();
    }
}
