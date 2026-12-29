package com.autoerd.controller.v1;

import com.autoerd.application.businessrule.BusinessRuleRequest;
import com.autoerd.application.businessrule.BusinessRuleResponse;
import com.autoerd.application.businessrule.BusinessRuleService;
import com.autoerd.application.businessrule.BusinessRuleValueItem;
import com.autoerd.application.project.ProjectService;
import com.autoerd.testsupport.ExcelFixtures;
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
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 이슈 #36 W5: 업무 규칙 Markdown 내보내기 API 와 내보내기 -> 가져오기 왕복. 예시 값은 모두 가상 데이터다.
 * 규칙은 파서를 거치지 않고 화면 등록과 같은 서비스로 만든다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ProjectBusinessRuleExportApiTest {

    private static final String BASE = "/api/v1/projects/{projectId}/business-rules";
    private static final String EXPORT = BASE + "/export";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private BusinessRuleService ruleService;

    private Long projectId;

    @BeforeEach
    void setUp() throws Exception {
        projectId = newProject();
    }

    private Long newProject() throws Exception {
        Long id = projectService.createProject("br-export-" + System.nanoTime(), "export", null).getId();
        upload(id, "member.xlsx", ExcelFixtures.standardKorean(
                new Object[]{"shop_member", "회원", 1, "member_id", "", "bigint", "20", "PRI", "NO", "", ""},
                new Object[]{"shop_member", "회원", 2, "member_status", "회원 상태", "char", "1", "", "NO", "", ""}));
        upload(id, "order.xlsx", ExcelFixtures.standardKorean(
                new Object[]{"shop_order", "주문", 1, "order_id", "", "bigint", "20", "PRI", "NO", "", ""},
                new Object[]{"shop_order", "주문", 2, "order_status", "주문 상태", "varchar", "2", "", "NO", "", ""},
                new Object[]{"shop_order", "주문", 3, "ordered_at", "주문일시", "datetime", "", "", "NO", "", ""},
                new Object[]{"shop_order", "주문", 4, "deleted_yn", "삭제 여부", "char", "1", "", "NO", "", "N"}));
        upload(id, "payment.xlsx", ExcelFixtures.standardKorean(
                new Object[]{"shop_payment", "결제", 1, "payment_id", "", "bigint", "20", "PRI", "NO", "", ""},
                new Object[]{"shop_payment", "결제", 2, "order_id", "", "bigint", "20", "MUL", "NO", "", ""}));
        return id;
    }

    private void upload(Long id, String filename, byte[] content) throws Exception {
        mockMvc.perform(multipart("/api/v1/projects/{projectId}/schemas:import", id)
                        .file(new MockMultipartFile("files", filename, "application/octet-stream", content)))
                .andExpect(status().isOk());
    }

    private static BusinessRuleValueItem item(String code, String label) {
        return new BusinessRuleValueItem(code, label);
    }

    private static BusinessRuleRequest term(String term, String aliases, String table, String column,
                                            String condition, List<BusinessRuleValueItem> values,
                                            String description, Boolean enabled) {
        return new BusinessRuleRequest("TERM", term, aliases, table, column, null, condition, values, null,
                description, enabled);
    }

    private static BusinessRuleRequest columnValues(String table, String column, BusinessRuleValueItem... values) {
        return new BusinessRuleRequest("COLUMN_VALUES", null, null, table, column, null, null, List.of(values),
                null, null, null);
    }

    /** 유형 전부와 특수 문자, 여러 값 행, 선택 키, 사용 안 함을 담은 규칙 묶음. */
    private static List<BusinessRuleRequest> variedRules() {
        return List.of(
                term("취소 주문: 전체 `확인` # -> <b>", "취소된 주문, 주문: 취소", "shop_order", null,
                        "`order_status` IN ('C1', 'C2') OR `order_status` = `deleted_yn`", null,
                        "비율 = 10% : <!-- 주석 아님 --> \"따옴표\" | 표 | * 별표 \\ 역슬래시", null),
                term("휴면 회원", null, "shop_member", "member_status", null,
                        List.of(item("D", "휴면 = 1년: 미접속"), item("S", null), item("X:1", "콜론 코드")), null, false),
                term("진행 주문", null, "shop_order", "order_status", "deleted_yn = 'N'",
                        List.of(item("P1", "`접수`")), null, null),
                term("컬럼만 있는 용어", null, "shop_order", "order_status", "order_id > 0", null, null, null),
                new BusinessRuleRequest("TABLE_DEFAULT_FILTER", null, null, "shop_order", null, null,
                        "deleted_yn  =  'N'", null, null, "## 용어: 제목처럼 보이는 설명", null),
                new BusinessRuleRequest("PERIOD_COLUMN", null, null, "shop_order", "ordered_at", null, null, null,
                        null, null, false),
                new BusinessRuleRequest("JOIN_WITH", null, null, "shop_order", null, "shop_payment",
                        "shop_payment.order_id = shop_order.order_id", null, true, "결제 함께 조회", null),
                new BusinessRuleRequest("JOIN_WITH", null, null, "shop_member", null, "shop_order", null, null,
                        false, null, null),
                columnValues("shop_order", "order_status", item("C1", "고객: 취소"), item("C2", null),
                        item("설명", "예약 키와 같은 코드"), item("사용", null), item("조건", "예약 키 아님"),
                        item("A=B", "등호"), item("- x", "목록 기호"), item("0", "숫자 0")));
    }

    private void create(Long id, List<BusinessRuleRequest> rules) {
        rules.forEach(rule -> ruleService.create(id, rule));
    }

    private byte[] export(Long id) throws Exception {
        return mockMvc.perform(get(EXPORT, id))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
    }

    private ResultActions preview(Long id, byte[] markdown) throws Exception {
        return mockMvc.perform(multipart(BASE + "/import/preview", id).file(file(markdown)));
    }

    private static MockMultipartFile file(byte[] markdown) {
        return new MockMultipartFile("file", "rules.md", "text/markdown", markdown);
    }

    @Test
    @DisplayName("내보낸 파일을 같은 프로젝트에 가져오면 모든 항목이 SKIP_SAME 이고 오류가 없다")
    void roundTrip_sameProject() throws Exception {
        create(projectId, variedRules());
        int count = variedRules().size();

        preview(projectId, export(projectId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSections").value(count))
                .andExpect(jsonPath("$.items", hasSize(count)))
                .andExpect(jsonPath("$.items[*].action", everyItem(is("SKIP_SAME"))))
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andExpect(jsonPath("$.summary.skipSame").value(count));
    }

    @Test
    @DisplayName("내보낸 파일을 규칙이 없는 다른 프로젝트에 가져오면 같은 규칙이 같은 순서로 복원된다")
    void roundTrip_emptyProject() throws Exception {
        create(projectId, variedRules());
        Long target = newProject();

        mockMvc.perform(multipart(BASE + "/import", target).file(file(export(projectId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(variedRules().size()));

        List<BusinessRuleResponse> restored = ruleService.list(target, null, null);
        assertThat(restored).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id", "createdAt", "updatedAt")
                .containsExactlyElementsOf(ruleService.list(projectId, null, null));
        assertThat(export(target)).isEqualTo(export(projectId));
    }

    @Test
    @DisplayName("GET /export 는 GET /{ruleId} 보다 우선 매칭되어 Markdown 첨부 파일로 내려온다")
    void export_takesPrecedenceOverRuleId() throws Exception {
        create(projectId, List.of(columnValues("shop_order", "order_status", item("C1", "고객 취소"))));
        Long ruleId = ruleService.list(projectId, null, null).get(0).id();

        mockMvc.perform(get(EXPORT, projectId))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/markdown;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"business-rules-" + projectId + ".md\""));
        mockMvc.perform(get(BASE + "/{ruleId}", projectId, ruleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ruleId));
        mockMvc.perform(get(BASE + "/exports", projectId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("경로 값 형식이 올바르지 않습니다: ruleId"));
    }

    @Test
    @DisplayName("규칙이 0건이면 200 이고 절 없이 안내 주석만 있다. 가져오면 규칙 절이 없다는 400 이다")
    void export_empty() throws Exception {
        byte[] body = export(projectId);

        assertThat(new String(body, StandardCharsets.UTF_8))
                .isEqualTo("# 업무 규칙\n\n<!-- 등록된 업무 규칙이 없습니다 -->\n");
        preview(projectId, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("규칙 절(## 유형: 대상)이 없습니다"));
    }

    @Test
    @DisplayName("삭제한 규칙과 다른 프로젝트의 규칙은 내보내지 않는다")
    void export_onlyActiveRulesOfProject() throws Exception {
        create(projectId, List.of(
                columnValues("shop_order", "order_status", item("C1", "남는 규칙")),
                columnValues("shop_member", "member_status", item("D", "지울 규칙"))));
        ruleService.delete(projectId, ruleService.list(projectId, null, null).get(1).id());
        create(newProject(), List.of(columnValues("shop_order", "deleted_yn", item("Y", "다른 프로젝트 규칙"))));

        assertThat(new String(export(projectId), StandardCharsets.UTF_8))
                .contains("남는 규칙")
                .doesNotContain("지울 규칙", "다른 프로젝트 규칙");
    }

    @Test
    @DisplayName("양식으로 표현할 수 없는 규칙은 규칙 ID 주석으로 남기고 나머지는 그대로 왕복된다")
    void export_unrepresentableRule() throws Exception {
        create(projectId, List.of(
                columnValues("shop_order", "order_status", item("A:B", "콜론 코드")),
                columnValues("shop_order", "deleted_yn", item("Y", "삭제"))));
        Long omittedId = ruleService.list(projectId, null, null).get(0).id();

        byte[] body = export(projectId);

        assertThat(new String(body, StandardCharsets.UTF_8)).contains("규칙 ID " + omittedId).doesNotContain("A:B");
        preview(projectId, body)
                .andExpect(jsonPath("$.totalSections").value(1))
                .andExpect(jsonPath("$.items[0].action").value("SKIP_SAME"))
                .andExpect(jsonPath("$.errors", hasSize(0)));
    }

    @Test
    @DisplayName("식별 키가 같은 규칙이 2건이면 둘 다 내보내고, 가져올 때 두 번째 절이 파일 안 중복 오류가 된다")
    void export_duplicateRules() throws Exception {
        create(projectId, List.of(
                columnValues("shop_order", "order_status", item("C1", "첫 번째")),
                columnValues("shop_order", "order_status", item("C1", "두 번째"))));

        preview(projectId, export(projectId))
                .andExpect(jsonPath("$.totalSections").value(2))
                .andExpect(jsonPath("$.summary.skipSame").value(1))
                .andExpect(jsonPath("$.summary.error").value(1));
    }

    @Test
    @DisplayName("없는 프로젝트는 양식 내려받기와 같은 400 오류다")
    void export_unknownProject() throws Exception {
        mockMvc.perform(get(EXPORT, 999_999_999L))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"error\": \"프로젝트를 찾을 수 없습니다: 999999999\"}"));
    }
}
