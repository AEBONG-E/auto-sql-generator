package com.autoerd.controller.v1;

import com.autoerd.application.businessrule.BusinessRulePlan;
import com.autoerd.application.businessrule.BusinessRuleService;
import com.autoerd.application.project.ProjectService;
import com.autoerd.domain.sql.port.SqlMetadataProvider;
import com.autoerd.infrastructure.persistence.jpa.repository.ProjectBusinessRuleRepository;
import com.autoerd.testsupport.ExcelFixtures;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 이슈 #36 W2: 업무 규칙 Markdown 가져오기 API (설계 3절, 6.2 통합 표).
 * 가상 정의서(shop_member, shop_order, shop_payment)를 올린 프로젝트에서 확인한다. 예시 값은 모두 가상 데이터다.
 * 클래스 단위 @Transactional 로 각 테스트를 롤백해 격리한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ProjectBusinessRuleImportApiTest {

    private static final String BASE = "/api/v1/projects/{projectId}/business-rules";
    private static final String PREVIEW = BASE + "/import/preview";
    private static final String IMPORT = BASE + "/import";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private ProjectBusinessRuleRepository ruleRepository;
    @Autowired
    private BusinessRuleService businessRuleService;
    @Autowired
    private SqlMetadataProvider metadataProvider;

    private Long projectId;

    @BeforeEach
    void setUp() throws Exception {
        projectId = projectService.createProject("br-import-" + System.nanoTime(), "import", null).getId();
        upload("member.xlsx", ExcelFixtures.standardKorean(
                new Object[]{"shop_member", "회원", 1, "member_id", "", "bigint", "20", "PRI", "NO", "", ""},
                new Object[]{"shop_member", "회원", 2, "member_status", "회원 상태", "char", "1", "", "NO", "", ""}));
        upload("order.xlsx", ExcelFixtures.standardKorean(
                new Object[]{"shop_order", "주문", 1, "order_id", "", "bigint", "20", "PRI", "NO", "", ""},
                new Object[]{"shop_order", "주문", 2, "order_status", "주문 상태", "varchar", "2", "", "NO", "", ""},
                new Object[]{"shop_order", "주문", 3, "ordered_at", "주문일시", "datetime", "", "", "NO", "", ""},
                new Object[]{"shop_order", "주문", 4, "deleted_yn", "삭제 여부", "char", "1", "", "NO", "", "N"}));
        upload("payment.xlsx", ExcelFixtures.standardKorean(
                new Object[]{"shop_payment", "결제", 1, "payment_id", "", "bigint", "20", "PRI", "NO", "", ""},
                new Object[]{"shop_payment", "결제", 2, "order_id", "", "bigint", "20", "MUL", "NO", "", ""}));
    }

    private void upload(String filename, byte[] content) throws Exception {
        mockMvc.perform(multipart("/api/v1/projects/{projectId}/schemas:import", projectId)
                        .file(new MockMultipartFile("files", filename, "application/octet-stream", content)))
                .andExpect(status().isOk());
    }

    private static MockMultipartFile md(String... lines) {
        return file("rules.md", String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
    }

    private static MockMultipartFile file(String filename, byte[] bytes) {
        return new MockMultipartFile("file", filename, "text/markdown", bytes);
    }

    private ResultActions preview(MockMultipartFile file) throws Exception {
        return mockMvc.perform(multipart(PREVIEW, projectId).file(file));
    }

    private ResultActions confirm(MockMultipartFile file, String allowPartial) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart(IMPORT, projectId).file(file);
        if (allowPartial != null) {
            request.param("allowPartial", allowPartial);
        }
        return mockMvc.perform(request);
    }

    private static byte[] template() throws IOException {
        try (InputStream in = ProjectBusinessRuleImportApiTest.class
                .getResourceAsStream("/business-rules/import-template.md")) {
            assertThat(in).isNotNull();
            return in.readAllBytes();
        }
    }

    private long ruleCount() {
        return ruleRepository.countByProjectIdAndIsDeletedFalse(projectId);
    }

    @Test
    @DisplayName("정상 파일 미리보기는 200 이고 등록 대상과 정규화된 규칙을 돌려주며 DB 는 바뀌지 않는다")
    void preview_template() throws Exception {
        preview(file("rules.md", template()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSections").value(6))
                .andExpect(jsonPath("$.items", hasSize(6)))
                .andExpect(jsonPath("$.items[0].line").value(30))
                .andExpect(jsonPath("$.items[0].heading").value("용어: 취소 주문"))
                .andExpect(jsonPath("$.items[0].action").value("CREATE"))
                .andExpect(jsonPath("$.items[0].existingRuleId").doesNotExist())
                .andExpect(jsonPath("$.items[0].rule.ruleType").value("TERM"))
                .andExpect(jsonPath("$.items[0].rule.termAliases").value("취소된 주문, 주문 취소"))
                .andExpect(jsonPath("$.items[0].rule.valueItems", hasSize(0)))
                .andExpect(jsonPath("$.items[0].rule.autoInclude").value(false))
                .andExpect(jsonPath("$.items[0].rule.enabled").value(true))
                .andExpect(jsonPath("$.items[4].rule.autoInclude").value(true))
                .andExpect(jsonPath("$.items[5].rule.valueItems[1].code").value("C2"))
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andExpect(jsonPath("$.errorsTruncated").value(false))
                .andExpect(jsonPath("$.summary.create").value(6))
                .andExpect(jsonPath("$.summary.skipSame").value(0))
                .andExpect(jsonPath("$.summary.conflict").value(0))
                .andExpect(jsonPath("$.summary.error").value(0))
                .andExpect(jsonPath("$.limit.current").value(0))
                .andExpect(jsonPath("$.limit.max").value(500))
                .andExpect(jsonPath("$.limit.afterImport").value(6))
                .andExpect(jsonPath("$.limit.exceeded").value(false));

        assertThat(ruleCount()).isZero();
    }

    @Test
    @DisplayName("정상 파일 확정은 201 이고 목록 API 에 건수만큼 보인다 (확장자는 대소문자 무시)")
    void confirm_template() throws Exception {
        String body = confirm(file("rules.MD", template()), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(6))
                .andExpect(jsonPath("$.skippedSame").value(0))
                .andExpect(jsonPath("$.conflict").value(0))
                .andExpect(jsonPath("$.error").value(0))
                .andExpect(jsonPath("$.createdRuleIds", hasSize(6)))
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andReturn().getResponse().getContentAsString();
        int firstId = JsonPath.read(body, "$.createdRuleIds[0]");

        mockMvc.perform(get(BASE, projectId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(6)))
                .andExpect(jsonPath("$[0].id").value(firstId))
                .andExpect(jsonPath("$[0].term").value("취소 주문"))
                .andExpect(jsonPath("$[5].ruleType").value("COLUMN_VALUES"));
    }

    @Test
    @DisplayName("이름은 대소문자를 무시해 찾고 메타데이터 원래 표기로 바꿔 저장한다")
    void confirm_usesOriginalNames() throws Exception {
        confirm(md("## 기간 기준: SHOP_ORDER", "- 컬럼: Ordered_At"), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(1));

        mockMvc.perform(get(BASE, projectId))
                .andExpect(jsonPath("$[0].tableName").value("shop_order"))
                .andExpect(jsonPath("$[0].columnName").value("ordered_at"));
    }

    @Test
    @DisplayName("없는 테이블과 없는 컬럼은 해당 키 행(제목에서 온 값이면 제목 행)과 메시지로 오류를 돌려준다")
    void preview_missingTableAndColumn() throws Exception {
        preview(md(
                "## 기본 조건: shop_nothing",
                "- 조건: a = 1",
                "## 용어: 휴면 회원",
                "- 테이블: shop_member",
                "- 컬럼: member_stat",
                "- 값: D = 휴면",
                "## 용어: 취소 주문",
                "- 조건: a = 1",
                "- 테이블: shop_nothing"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSections").value(3))
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.errors", hasSize(3)))
                .andExpect(jsonPath("$.errors[0].line").value(1))
                .andExpect(jsonPath("$.errors[0].heading").value("기본 조건: shop_nothing"))
                .andExpect(jsonPath("$.errors[0].key").doesNotExist())
                .andExpect(jsonPath("$.errors[0].message").value("테이블을 찾을 수 없습니다: shop_nothing"))
                .andExpect(jsonPath("$.errors[1].line").value(5))
                .andExpect(jsonPath("$.errors[1].key").value("컬럼"))
                .andExpect(jsonPath("$.errors[1].message").value("컬럼을 찾을 수 없습니다: shop_member.member_stat"))
                .andExpect(jsonPath("$.errors[2].line").value(9))
                .andExpect(jsonPath("$.errors[2].key").value("테이블"))
                .andExpect(jsonPath("$.summary.error").value(3));
    }

    @Test
    @DisplayName("조건식의 세미콜론과 주석 기호는 검증기 메시지 그대로 조건 키 행 오류")
    void preview_unsafeCondition() throws Exception {
        preview(md(
                "## 기본 조건: shop_order",
                "- 설명: 삭제 제외",
                "- 조건: deleted_yn = 'N';",
                "## 함께 쓰는 테이블: shop_order -> shop_payment",
                "- 조인: shop_payment.order_id = shop_order.order_id -- 결제"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors", hasSize(2)))
                .andExpect(jsonPath("$.errors[0].line").value(3))
                .andExpect(jsonPath("$.errors[0].key").value("조건"))
                .andExpect(jsonPath("$.errors[0].message").value("conditionText에는 세미콜론(;)을 넣을 수 없습니다"))
                .andExpect(jsonPath("$.errors[1].line").value(5))
                .andExpect(jsonPath("$.errors[1].key").value("조인"))
                .andExpect(jsonPath("$.errors[1].message")
                        .value("conditionText에는 주석 기호(--, /*, */)를 넣을 수 없습니다"));
    }

    @Test
    @DisplayName("값 목록 51개와 code 중복은 절 제목 행, 값 항목 오류는 그 값 행 (valueItems[10] 과 [1] 을 구분한다)")
    void preview_valueItemErrors() throws Exception {
        List<String> lines = new ArrayList<>(List.of("## 값 목록: shop_order.order_status"));
        for (int i = 0; i < 51; i++) {
            lines.add("- V" + i + ": 값 " + i);
        }
        lines.addAll(List.of("## 값 목록: shop_member.member_status", "- D: 휴면", "- D: 중복"));
        int longCodeHeading = lines.size() + 1;
        lines.add("## 용어: 긴 코드");
        lines.add("- 테이블: shop_order");
        lines.add("- 컬럼: order_status");
        for (int i = 0; i < 10; i++) {
            lines.add("- 값: C" + i);
        }
        lines.add("- 값: " + "X".repeat(101));

        preview(md(lines.toArray(String[]::new)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors", hasSize(3)))
                .andExpect(jsonPath("$.errors[0].line").value(1))
                .andExpect(jsonPath("$.errors[0].message").value("valueItems는 50개를 넘을 수 없습니다"))
                .andExpect(jsonPath("$.errors[1].line").value(53))
                .andExpect(jsonPath("$.errors[1].key").doesNotExist())
                .andExpect(jsonPath("$.errors[1].message").value("valueItems에 중복된 code가 있습니다: D"))
                .andExpect(jsonPath("$.errors[2].line").value(longCodeHeading + 13))
                .andExpect(jsonPath("$.errors[2].key").value("값"))
                .andExpect(jsonPath("$.errors[2].message").value("valueItems[10].code은(는) 100자를 넘을 수 없습니다"));
    }

    @Test
    @DisplayName("파서 오류도 같은 오류 목록에 행 순서로 담는다")
    void preview_parserErrors() throws Exception {
        preview(md("## 기간 기준: shop_order", "- 컬럼: ordered_at", "## 규칙: x", "## 기본 조건: shop_order",
                "- 컬럼: deleted_yn"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSections").value(3))
                .andExpect(jsonPath("$.summary.create").value(1))
                .andExpect(jsonPath("$.summary.error").value(2))
                .andExpect(jsonPath("$.errors[0].line").value(3))
                .andExpect(jsonPath("$.errors[0].message").value("알 수 없는 규칙 유형입니다: 규칙"))
                .andExpect(jsonPath("$.errors[1].line").value(5))
                .andExpect(jsonPath("$.errors[1].key").value("컬럼"));
    }

    @Test
    @DisplayName("오류가 200건을 넘으면 200건만 담고 errorsTruncated 이며 summary.error 는 전체 건수다")
    void preview_errorsTruncated() throws Exception {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < 201; i++) {
            lines.add("## 규칙: " + i);
        }
        preview(md(lines.toArray(String[]::new)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSections").value(201))
                .andExpect(jsonPath("$.errors", hasSize(200)))
                .andExpect(jsonPath("$.errors[199].line").value(200))
                .andExpect(jsonPath("$.errorsTruncated").value(true))
                .andExpect(jsonPath("$.summary.error").value(201));
    }

    @Test
    @DisplayName("같은 파일을 두 번 확정하면 두 번째는 전부 SKIP_SAME 이고 created 0")
    void confirmTwice_skipsSame() throws Exception {
        String body = confirm(file("rules.md", template()), null)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int firstId = JsonPath.read(body, "$.createdRuleIds[0]");

        preview(file("rules.md", template()))
                .andExpect(jsonPath("$.summary.skipSame").value(6))
                .andExpect(jsonPath("$.summary.create").value(0))
                .andExpect(jsonPath("$.items[0].action").value("SKIP_SAME"))
                .andExpect(jsonPath("$.items[0].existingRuleId").value(firstId))
                .andExpect(jsonPath("$.limit.current").value(6))
                .andExpect(jsonPath("$.limit.afterImport").value(6));
        confirm(file("rules.md", template()), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(0))
                .andExpect(jsonPath("$.skippedSame").value(6));
        assertThat(ruleCount()).isEqualTo(6);
    }

    @Test
    @DisplayName("식별 키가 같고 내용이 다르면 CONFLICT 와 기존 규칙 ID. 기본 조건은 공백만 다르면 같은 식별 키다")
    void preview_conflict() throws Exception {
        String body = confirm(md("## 용어: 취소 주문", "- 테이블: shop_order", "- 조건: order_status = 'C1'",
                "## 기본 조건: shop_order", "- 조건: deleted_yn = 'N'"), null)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int termId = JsonPath.read(body, "$.createdRuleIds[0]");
        int filterId = JsonPath.read(body, "$.createdRuleIds[1]");

        preview(md("## 용어: 취소 주문", "- 테이블: SHOP_ORDER", "- 조건: order_status IN ('C1', 'C2')",
                "## 기본 조건: shop_order", "- 조건: deleted_yn   =  'N'"))
                .andExpect(jsonPath("$.items[0].action").value("CONFLICT"))
                .andExpect(jsonPath("$.items[0].existingRuleId").value(termId))
                .andExpect(jsonPath("$.items[1].action").value("CONFLICT"))
                .andExpect(jsonPath("$.items[1].existingRuleId").value(filterId))
                .andExpect(jsonPath("$.summary.conflict").value(2));
    }

    @Test
    @DisplayName("파일 안에서 식별 키가 겹치면 두 번째 절을 오류로 표시한다")
    void preview_duplicateInFile() throws Exception {
        preview(md("## 기간 기준: shop_order", "- 컬럼: ordered_at", "## 기간 기준: Shop_Order",
                "- 컬럼: ordered_at", "- 설명: 다른 설명"))
                .andExpect(jsonPath("$.totalSections").value(2))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].line").value(3))
                .andExpect(jsonPath("$.errors[0].heading").value("기간 기준: Shop_Order"))
                .andExpect(jsonPath("$.errors[0].message").value("같은 파일 안에 같은 규칙이 이미 있습니다 (1행)"));
    }

    private static final String[] PARTIAL = {
            "## 기간 기준: shop_order", "- 컬럼: ordered_at",
            "## 기본 조건: shop_nothing", "- 조건: a = 1",
            "## 함께 쓰는 테이블: shop_order -> shop_payment"};

    @Test
    @DisplayName("오류가 있는 파일을 allowPartial 없이 확정하면 400, 미리보기 본문을 함께 주고 등록 0건")
    void confirm_withErrors_rejected() throws Exception {
        confirm(md(PARTIAL), "false")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("오류 1건, 충돌 0건이 있어 등록하지 않았습니다"))
                .andExpect(jsonPath("$.preview.summary.create").value(2))
                .andExpect(jsonPath("$.preview.errors[0].line").value(3));
        confirm(md(PARTIAL), null).andExpect(status().isBadRequest());
        assertThat(ruleCount()).isZero();
    }

    @Test
    @DisplayName("충돌이 있는 파일도 allowPartial 없이 확정하면 400")
    void confirm_withConflict_rejected() throws Exception {
        confirm(md("## 기본 조건: shop_order", "- 조건: deleted_yn = 'N'"), null).andExpect(status().isCreated());
        confirm(md("## 기본 조건: shop_order", "- 조건: deleted_yn = 'N'", "- 사용: 아니오",
                "## 기간 기준: shop_order", "- 컬럼: ordered_at"), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("오류 0건, 충돌 1건이 있어 등록하지 않았습니다"));
        assertThat(ruleCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("allowPartial=true 면 오류를 뺀 나머지만 201 로 등록한다")
    void confirm_allowPartial() throws Exception {
        confirm(md(PARTIAL), "TRUE")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(2))
                .andExpect(jsonPath("$.error").value(1))
                .andExpect(jsonPath("$.errors[0].message").value("테이블을 찾을 수 없습니다: shop_nothing"));
        assertThat(ruleCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("allowPartial 이 true/false 가 아니면 400")
    void confirm_invalidAllowPartial() throws Exception {
        confirm(md(PARTIAL), "maybe")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("allowPartial은 true 또는 false 여야 합니다"));
    }

    @Test
    @DisplayName("파일 단위 오류: 확장자, 빈 파일, 파일 없음, 1MB 초과, UTF-8 아님, 규칙 절 0개는 400")
    void fileLevelErrors() throws Exception {
        preview(file("rules.txt", "## 기간 기준: shop_order".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Markdown 파일(.md, .markdown)만 올릴 수 있습니다"));
        preview(file("rules.md", new byte[0]))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("빈 파일입니다"));
        mockMvc.perform(multipart(PREVIEW, projectId).param("allowPartial", "true"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("파일이 필요합니다"));
        byte[] big = new byte[1048577];
        Arrays.fill(big, (byte) 'a');
        preview(file("rules.md", big))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("파일 크기는 1048576바이트를 넘을 수 없습니다"));
        preview(file("rules.md", new byte[]{'#', ' ', (byte) 0xC3, (byte) 0x28}))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("UTF-8 로 인코딩된 파일만 올릴 수 있습니다"));
        confirm(md("# 제목만 있는 문서", "설명"), "true")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("규칙 절(## 유형: 대상)이 없습니다"));
        assertThat(ruleCount()).isZero();
    }

    @Test
    @DisplayName("공백으로 4000자를 넘긴 절 제목도 500 이 아니라 200 미리보기의 행 오류다 (QA B1)")
    void preview_longHeadingPaddedWithSpaces() throws Exception {
        preview(md("## 기본 조건: t" + " ".repeat(4000), "- 조건: a = 1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSections").value(1))
                .andExpect(jsonPath("$.errors[0].line").value(1))
                .andExpect(jsonPath("$.errors[0].heading").value("기본 조건: t"))
                .andExpect(jsonPath("$.errors[0].message").value("한 줄은 4000자를 넘을 수 없습니다"));
        confirm(md("## 기본 조건: t" + " ".repeat(4000), "- 조건: a = 1"), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("오류 1건, 충돌 0건이 있어 등록하지 않았습니다"));
    }

    @Test
    @DisplayName("BOM 과 CRLF 가 있는 .markdown 파일도 행 번호를 맞춰 해석한다")
    void bomAndCrlf() throws Exception {
        byte[] bytes = ("﻿# 제목\r\n\r\n## 기간 기준: shop_order\r\n- 컬럼: ordered_at\r\n")
                .getBytes(StandardCharsets.UTF_8);
        preview(file("rules.markdown", bytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].line").value(3));
    }

    @Test
    @DisplayName("없는 프로젝트는 기존과 같은 400 오류")
    void unknownProject() throws Exception {
        mockMvc.perform(multipart(PREVIEW, 999999L).file(md("## 기간 기준: shop_order", "- 컬럼: ordered_at")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("프로젝트를 찾을 수 없습니다: 999999"));
        mockMvc.perform(multipart(IMPORT, 999999L).file(md("## 기간 기준: shop_order", "- 컬럼: ordered_at")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("프로젝트를 찾을 수 없습니다: 999999"));
        mockMvc.perform(get(BASE + "/import/template", 999999L))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("프로젝트를 찾을 수 없습니다: 999999"));
    }

    @Test
    @DisplayName("양식 내려받기는 text/markdown 첨부 파일이고 예시 파일과 내용이 같다")
    void downloadTemplate() throws Exception {
        byte[] body = mockMvc.perform(get(BASE + "/import/template", projectId))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/markdown;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"business-rules-template.md\""))
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(body).isEqualTo(template());
    }

    @Test
    @DisplayName("확정한 규칙은 다음 SQL 생성 계획에 바로 들어간다")
    void confirmedRulesAppearInPlan() throws Exception {
        confirm(file("rules.md", template()), null).andExpect(status().isCreated());

        BusinessRulePlan plan = businessRuleService.planForQuery(projectId, "취소 주문 목록",
                metadataProvider.getCurrentSnapshot(projectId));

        assertThat(plan.hasRules()).isTrue();
        assertThat(plan.forcedTables()).containsExactly("shop_order");
    }
}
