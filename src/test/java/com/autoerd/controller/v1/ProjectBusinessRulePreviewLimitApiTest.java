package com.autoerd.controller.v1;

import com.autoerd.application.project.ProjectService;
import com.autoerd.testsupport.ExcelFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 이슈 #24 W2: preview 가 문자 상한(app.llm.business-rules.max-chars)과 우선순위 절단을 반영한다. 상한을 90 으로 낮춰 확인한다.
 */
@SpringBootTest(properties = "app.llm.business-rules.max-chars=90")
@AutoConfigureMockMvc
@Transactional
class ProjectBusinessRulePreviewLimitApiTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ProjectService projectService;

    private void createRule(Long projectId, String json) throws Exception {
        mockMvc.perform(post("/api/v1/projects/{projectId}/business-rules", projectId)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("preview 규칙 목록은 우선순위 순이고 상한을 넘는 규칙은 빠지며 truncatedRuleCount 로 센다")
    void preview_appliesCharLimitInPriorityOrder() throws Exception {
        Long projectId = projectService.createProject("br-preview-limit", "limit", null).getId();
        mockMvc.perform(multipart("/api/v1/projects/{projectId}/schemas:import", projectId)
                        .file(new MockMultipartFile("files", "o.xlsx", "application/octet-stream",
                                ExcelFixtures.standardKorean(
                                        new Object[]{"shop_order", "주문", 1, "order_id", "", "bigint", "20", "PRI", "NO", "", ""},
                                        new Object[]{"shop_order", "주문", 2, "ordered_at", "", "datetime", "", "", "NO", "", ""},
                                        new Object[]{"shop_order", "주문", 3, "deleted_yn", "", "char", "1", "", "NO", "", ""},
                                        new Object[]{"shop_payment", "결제", 1, "order_id", "", "bigint", "20", "", "NO", "", ""}))))
                .andExpect(status().isOk());

        // 길이(접두어 20 포함): JOIN 20+10+12=42, PERIOD 20+10+10=40, FILTER 20+10+16=46
        createRule(projectId, """
                {"ruleType":"JOIN_WITH","tableName":"shop_order","relatedTableName":"shop_payment","autoInclude":true}""");
        createRule(projectId, """
                {"ruleType":"PERIOD_COLUMN","tableName":"shop_order","columnName":"ordered_at"}""");
        createRule(projectId, """
                {"ruleType":"TABLE_DEFAULT_FILTER","tableName":"shop_order","conditionText":"deleted_yn = 'N'"}""");

        mockMvc.perform(post("/api/v1/projects/{projectId}/business-rules/preview", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"주문 목록\",\"tables\":[\"shop_order\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.selectedTables").value(contains("shop_order", "shop_payment")))
                .andExpect(jsonPath("$.rules[*].ruleType").value(contains("TABLE_DEFAULT_FILTER", "PERIOD_COLUMN")))
                .andExpect(jsonPath("$.truncatedRuleCount").value(1))
                .andExpect(jsonPath("$.skippedRuleCount").value(0));
    }
}
