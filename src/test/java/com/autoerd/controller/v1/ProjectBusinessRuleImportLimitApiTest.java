package com.autoerd.controller.v1;

import com.autoerd.application.project.ProjectService;
import com.autoerd.infrastructure.persistence.jpa.repository.ProjectBusinessRuleRepository;
import com.autoerd.testsupport.ExcelFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 이슈 #36 W2: 가져오기와 프로젝트당 업무 규칙 상한. 상한을 2 로 낮춰 확인한다 (설계 3.2, D8).
 */
@SpringBootTest(properties = "app.business-rules.max-per-project=2")
@AutoConfigureMockMvc
@Transactional
class ProjectBusinessRuleImportLimitApiTest {

    private static final String BASE = "/api/v1/projects/{projectId}/business-rules";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private ProjectBusinessRuleRepository ruleRepository;

    private Long projectId;

    @BeforeEach
    void setUp() throws Exception {
        projectId = projectService.createProject("br-import-limit-" + System.nanoTime(), "limit", null).getId();
        mockMvc.perform(multipart("/api/v1/projects/{projectId}/schemas:import", projectId)
                        .file(new MockMultipartFile("files", "o.xlsx", "application/octet-stream",
                                ExcelFixtures.standardKorean(
                                        new Object[]{"shop_order", "주문", 1, "order_id", "", "bigint", "20", "PRI", "NO", "", ""},
                                        new Object[]{"shop_order", "주문", 2, "ordered_at", "", "datetime", "", "", "NO", "", ""},
                                        new Object[]{"shop_order", "주문", 3, "deleted_yn", "", "char", "1", "", "NO", "", ""}))))
                .andExpect(status().isOk());
    }

    private static MockMultipartFile md(String... lines) {
        return new MockMultipartFile("file", "rules.md", "text/markdown",
                String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("현재 규칙 수 + 등록 대상 수가 상한을 넘으면 미리보기는 exceeded, 확정은 400 이고 등록 0건")
    void overLimit() throws Exception {
        mockMvc.perform(multipart(BASE + "/import", projectId).file(md("## 기간 기준: shop_order", "- 컬럼: ordered_at")))
                .andExpect(status().isCreated());
        MockMultipartFile two = md("## 기본 조건: shop_order", "- 조건: deleted_yn = 'N'",
                "## 용어: 주문", "- 테이블: shop_order", "- 조건: deleted_yn = 'N'");

        mockMvc.perform(multipart(BASE + "/import/preview", projectId).file(two))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.limit.current").value(1))
                .andExpect(jsonPath("$.limit.max").value(2))
                .andExpect(jsonPath("$.limit.afterImport").value(3))
                .andExpect(jsonPath("$.limit.exceeded").value(true));
        mockMvc.perform(multipart(BASE + "/import", projectId).file(two).param("allowPartial", "true"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value("업무 규칙은 프로젝트당 2개까지 등록할 수 있습니다 (현재 1개, 등록 대상 2개)"));

        assertThat(ruleRepository.countByProjectIdAndIsDeletedFalse(projectId)).isEqualTo(1);
    }

    @Test
    @DisplayName("규칙 절 수가 상한을 넘는 파일은 미리보기와 확정 모두 파일 전체를 400 으로 거절한다 (D8)")
    void tooManySections() throws Exception {
        MockMultipartFile three = md("## 기간 기준: shop_order", "- 컬럼: ordered_at",
                "## 규칙: 알 수 없음",
                "## 기본 조건: shop_order", "- 조건: deleted_yn = 'N'");

        mockMvc.perform(multipart(BASE + "/import/preview", projectId).file(three))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("규칙 절은 최대 2개까지 가져올 수 있습니다 (파일 3개)"));
        mockMvc.perform(multipart(BASE + "/import", projectId).file(three).param("allowPartial", "true"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("규칙 절은 최대 2개까지 가져올 수 있습니다 (파일 3개)"));

        assertThat(ruleRepository.countByProjectIdAndIsDeletedFalse(projectId)).isZero();
    }
}
