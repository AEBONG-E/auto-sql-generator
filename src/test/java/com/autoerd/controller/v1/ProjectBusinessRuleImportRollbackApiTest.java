package com.autoerd.controller.v1;

import com.autoerd.application.project.ProjectService;
import com.autoerd.infrastructure.persistence.jpa.entity.ProjectBusinessRuleEntity;
import com.autoerd.infrastructure.persistence.jpa.repository.MetadataProjectRepository;
import com.autoerd.infrastructure.persistence.jpa.repository.ProjectBusinessRuleRepository;
import com.autoerd.testsupport.ExcelFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.InputStream;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 이슈 #36 W2 (QA R7): 가져오기 확정 중 저장 단계에서 예외가 나면 이미 넣은 규칙까지 전부 되돌린다 (설계 3.2).
 *
 * <p>커밋과 롤백을 실제로 봐야 하므로 클래스 단위 @Transactional 을 쓰지 않는다. 테스트가 만든 프로젝트는
 * 끝나면 삭제 표시한다. 예시 값은 모두 가상 데이터다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ProjectBusinessRuleImportRollbackApiTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private MetadataProjectRepository projectRepository;
    @MockitoSpyBean
    private ProjectBusinessRuleRepository ruleRepository;

    private Long projectId;

    @BeforeEach
    void setUp() throws Exception {
        projectId = projectService.createProject("br-import-rollback-" + System.nanoTime(), "rollback", null).getId();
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

    @AfterEach
    void tearDown() {
        projectRepository.findById(projectId).ifPresent(project -> {
            project.setIsDeleted(true);
            projectRepository.save(project);
        });
    }

    private void upload(String filename, byte[] content) throws Exception {
        mockMvc.perform(multipart("/api/v1/projects/{projectId}/schemas:import", projectId)
                        .file(new MockMultipartFile("files", filename, "application/octet-stream", content)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("saveAll 이 규칙을 넣은 뒤 예외가 나면 확정 전체를 되돌려 등록 0건이다")
    void confirm_failureAfterInsert_rollsBackAll() throws Exception {
        byte[] template;
        try (InputStream in = getClass().getResourceAsStream("/business-rules/import-template.md")) {
            assertThat(in).isNotNull();
            template = in.readAllBytes();
        }
        AtomicLong insertedBeforeFailure = new AtomicLong(-1);
        // 저장소 프록시의 spy 에서는 callRealMethod 를 쓸 수 없어, 스텁하지 않은 save 로 건별 저장한 뒤 실패시킨다
        doAnswer(invocation -> {
            Iterable<ProjectBusinessRuleEntity> entities = invocation.getArgument(0);
            entities.forEach(ruleRepository::save);
            insertedBeforeFailure.set(ruleRepository.countByProjectIdAndIsDeletedFalse(projectId));
            throw new IllegalStateException("테스트용 저장 실패");
        }).when(ruleRepository).saveAll(anyIterable());

        mockMvc.perform(multipart("/api/v1/projects/{projectId}/business-rules/import", projectId)
                        .file(new MockMultipartFile("file", "rules.md", "text/markdown", template)))
                .andExpect(status().isInternalServerError());

        assertThat(insertedBeforeFailure.get()).as("예외 직전 같은 트랜잭션에서 보인 규칙 수").isEqualTo(6);
        assertThat(ruleRepository.countByProjectIdAndIsDeletedFalse(projectId)).as("롤백 후 규칙 수").isZero();
    }
}
