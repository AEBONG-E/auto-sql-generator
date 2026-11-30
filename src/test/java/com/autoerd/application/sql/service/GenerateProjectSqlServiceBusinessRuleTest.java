package com.autoerd.application.sql.service;

import com.autoerd.application.businessrule.BusinessRuleService;
import com.autoerd.application.project.ProjectService;
import com.autoerd.application.sql.usecase.GenerateProjectSqlCommand;
import com.autoerd.domain.businessrule.model.BusinessRuleType;
import com.autoerd.domain.sql.model.PromptBusinessRule;
import com.autoerd.domain.sql.model.SqlGenerationRequest;
import com.autoerd.domain.sql.model.SqlMetadataSnapshot;
import com.autoerd.domain.sql.model.SqlTableResolutionRequest;
import com.autoerd.domain.sql.port.SqlGenerationPort;
import com.autoerd.domain.sql.port.SqlMetadataProvider;
import com.autoerd.domain.sql.port.SqlTableResolverPort;
import com.autoerd.infrastructure.persistence.jpa.entity.ProjectBusinessRuleEntity;
import com.autoerd.infrastructure.persistence.jpa.repository.ProjectBusinessRuleRepository;
import com.autoerd.model.ColumnDef;
import com.autoerd.model.TableSchema;
import com.autoerd.service.TableCandidatePrefilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import reactor.core.publisher.Flux;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 이슈 #24 W2: 업무 규칙을 SQL 생성 흐름(Step1 후보/힌트, Step1 후 자동 포함, Step2 규칙 목록)에 연결.
 * 테스트 데이터는 가상 스키마(shop_member, shop_order, shop_payment)만 쓴다.
 */
@ExtendWith(OutputCaptureExtension.class)
class GenerateProjectSqlServiceBusinessRuleTest {

    private static final long PROJECT_ID = 1L;

    private final SqlMetadataProvider metadataProvider = mock(SqlMetadataProvider.class);
    private final SqlTableResolverPort tableResolver = mock(SqlTableResolverPort.class);
    private final SqlGenerationPort sqlGenerationPort = mock(SqlGenerationPort.class);
    private final TableCandidatePrefilter prefilter = mock(TableCandidatePrefilter.class);
    private final ProjectBusinessRuleRepository ruleRepository = mock(ProjectBusinessRuleRepository.class);

    private final TableSchema member = table("shop_member", "회원", "member_id", "member_name");
    private final TableSchema order = table("shop_order", "주문", "order_id", "member_id", "order_status",
            "ordered_at", "deleted_yn");
    private final TableSchema payment = table("shop_payment", null, "payment_id", "order_id", "paid_at");
    private final List<TableSchema> all = List.of(member, order, payment);

    private long nextId = 1;

    @BeforeEach
    void setUp() {
        when(metadataProvider.getCurrentSnapshot(PROJECT_ID)).thenReturn(new SqlMetadataSnapshot(all, List.of()));
        when(prefilter.prefilter(anyString(), anyList(), anyList())).thenReturn(all);
        when(sqlGenerationPort.generate(any())).thenReturn(Flux.just("SELECT 1;"));
    }

    private GenerateProjectSqlService service(int maxChars) {
        BusinessRuleService ruleService = new BusinessRuleService(ruleRepository, mock(ProjectService.class),
                metadataProvider, new ObjectMapper(), 500, maxChars);
        return new GenerateProjectSqlService(metadataProvider, tableResolver, sqlGenerationPort, prefilter, ruleService);
    }

    private static TableSchema table(String name, String description, String... columns) {
        List<ColumnDef> defs = Arrays.stream(columns)
                .map(c -> ColumnDef.builder().columnName(c).build())
                .toList();
        return TableSchema.builder().tableName(name).tableDescription(description).columns(defs).build();
    }

    private void givenRules(ProjectBusinessRuleEntity... rules) {
        when(ruleRepository.findAllByProjectIdAndIsDeletedFalseOrderByIdAsc(PROJECT_ID)).thenReturn(List.of(rules));
    }

    private ProjectBusinessRuleEntity.ProjectBusinessRuleEntityBuilder rule(BusinessRuleType type, String table) {
        return ProjectBusinessRuleEntity.builder().id(nextId++).projectId(PROJECT_ID).ruleType(type).tableName(table);
    }

    private ProjectBusinessRuleEntity cancelTerm() {
        return rule(BusinessRuleType.TERM, "shop_order").term("취소 주문").termAliases("취소된 주문")
                .conditionText("order_status IN ('C1', 'C2')").build();
    }

    private SqlTableResolutionRequest step1Request() {
        ArgumentCaptor<SqlTableResolutionRequest> captor = ArgumentCaptor.forClass(SqlTableResolutionRequest.class);
        verify(tableResolver).resolveRelevantTableNames(captor.capture());
        return captor.getValue();
    }

    private SqlGenerationRequest step2Request() {
        ArgumentCaptor<SqlGenerationRequest> captor = ArgumentCaptor.forClass(SqlGenerationRequest.class);
        verify(sqlGenerationPort).generate(captor.capture());
        return captor.getValue();
    }

    private static List<String> tableNames(SqlGenerationRequest request) {
        return request.metadataSnapshot().tables().stream().map(TableSchema::getTableName).toList();
    }

    @Test
    @DisplayName("규칙이 0건이면 Step1/Step2 요청이 기존 생성자로 만든 요청과 같다")
    void noRules_requestsUnchanged() {
        givenRules();
        when(tableResolver.resolveRelevantTableNames(any())).thenReturn(List.of("shop_order"));

        service(2000).generateSql(new GenerateProjectSqlCommand(PROJECT_ID, "취소된 주문 목록")).blockLast();

        assertThat(step1Request()).isEqualTo(new SqlTableResolutionRequest(PROJECT_ID, "취소된 주문 목록",
                List.of("shop_member", "shop_order", "shop_payment"), Map.of("shop_member", "회원", "shop_order", "주문")));
        SqlGenerationRequest step2 = step2Request();
        assertThat(step2).isEqualTo(new SqlGenerationRequest(PROJECT_ID, "취소된 주문 목록",
                new SqlMetadataSnapshot(List.of(order), List.of())));
        assertThat(step2.businessRules()).isEmpty();
    }

    @Test
    @DisplayName("별칭이 질의에 있으면 pre-filter 가 뺀 테이블도 Step1 후보에 들어가고 힌트가 붙으며 Step2 테이블에 포함된다")
    void matchedTerm_forcesCandidateAndHint() {
        givenRules(cancelTerm());
        when(prefilter.prefilter(anyString(), anyList(), anyList())).thenReturn(List.of(member));
        when(tableResolver.resolveRelevantTableNames(any())).thenReturn(List.of("shop_member"));

        service(2000).generateSql(new GenerateProjectSqlCommand(PROJECT_ID, "회원별 취소된주문 건수")).blockLast();

        SqlTableResolutionRequest step1 = step1Request();
        assertThat(step1.candidateTableNames()).containsExactly("shop_member", "shop_order");
        assertThat(step1.candidateTableDescriptions()).containsEntry("shop_order", "주문");
        assertThat(step1.termHints())
                .containsExactly(new SqlTableResolutionRequest.TermHint("취소 주문", "shop_order"));

        SqlGenerationRequest step2 = step2Request();
        assertThat(tableNames(step2)).containsExactly("shop_member", "shop_order");
        assertThat(step2.businessRules()).singleElement().satisfies(r -> {
            assertThat(r.ruleType()).isEqualTo(BusinessRuleType.TERM);
            assertThat(r.matchedInQuery()).isTrue();
            assertThat(r.term()).isEqualTo("취소 주문");
            assertThat(r.conditionText()).isEqualTo("order_status IN ('C1', 'C2')");
        });
    }

    @Test
    @DisplayName("용어가 질의에 없으면 후보와 힌트를 바꾸지 않는다")
    void unmatchedTerm_doesNotChangeStep1() {
        givenRules(cancelTerm());
        when(prefilter.prefilter(anyString(), anyList(), anyList())).thenReturn(List.of(member));
        when(tableResolver.resolveRelevantTableNames(any())).thenReturn(List.of("shop_member"));

        service(2000).generateSql(new GenerateProjectSqlCommand(PROJECT_ID, "회원 수")).blockLast();

        assertThat(step1Request()).isEqualTo(new SqlTableResolutionRequest(PROJECT_ID, "회원 수",
                List.of("shop_member"), Map.of("shop_member", "회원")));
        assertThat(tableNames(step2Request())).containsExactly("shop_member");
        assertThat(step2Request().businessRules()).isEmpty();
    }

    @Test
    @DisplayName("Step1 결과에 JOIN_WITH(autoInclude) 대상이 결정적으로 더해지고 양쪽이 선택된 JOIN 규칙이 넘어간다")
    void joinWith_autoIncludesRelatedTable() {
        givenRules(
                rule(BusinessRuleType.JOIN_WITH, "shop_order").relatedTableName("shop_payment")
                        .conditionText("shop_payment.order_id = shop_order.order_id").autoInclude(true).build(),
                rule(BusinessRuleType.JOIN_WITH, "shop_member").relatedTableName("shop_order")
                        .autoInclude(false).build());
        when(tableResolver.resolveRelevantTableNames(any())).thenReturn(List.of("shop_order"));

        service(2000).generateSql(new GenerateProjectSqlCommand(PROJECT_ID, "주문 목록")).blockLast();

        SqlGenerationRequest step2 = step2Request();
        assertThat(tableNames(step2)).containsExactly("shop_order", "shop_payment");
        assertThat(step2.businessRules()).extracting(PromptBusinessRule::ruleId).containsExactly(1L);
        assertThat(step2.businessRules().get(0).relatedTableName()).isEqualTo("shop_payment");
    }

    @Test
    @DisplayName("대상 없음(targetStatus != OK) 규칙은 강제 포함, 힌트, Step2 목록 모두에서 빠진다")
    void missingTarget_excluded() {
        givenRules(
                rule(BusinessRuleType.TERM, "shop_gone").term("취소 주문").conditionText("a = 1").build(),
                rule(BusinessRuleType.PERIOD_COLUMN, "shop_order").columnName("gone_at").build(),
                rule(BusinessRuleType.JOIN_WITH, "shop_order").relatedTableName("shop_gone").autoInclude(true).build());
        when(prefilter.prefilter(anyString(), anyList(), anyList())).thenReturn(List.of(member));
        when(tableResolver.resolveRelevantTableNames(any())).thenReturn(List.of("shop_order"));

        service(2000).generateSql(new GenerateProjectSqlCommand(PROJECT_ID, "취소 주문 목록")).blockLast();

        assertThat(step1Request().candidateTableNames()).containsExactly("shop_member");
        assertThat(step1Request().termHints()).isEmpty();
        assertThat(tableNames(step2Request())).containsExactly("shop_order");
        assertThat(step2Request().businessRules()).isEmpty();
    }

    @Test
    @DisplayName("Step2 규칙은 우선순위 순이고 문자 상한으로 잘리며, 로그에는 건수만 남고 질의/규칙 원문은 남지 않는다")
    void step2Rules_orderedTruncatedAndLogged(CapturedOutput output) {
        givenRules(
                rule(BusinessRuleType.JOIN_WITH, "shop_order").relatedTableName("shop_payment").autoInclude(true).build(),
                rule(BusinessRuleType.PERIOD_COLUMN, "shop_order").columnName("ordered_at").build(),
                rule(BusinessRuleType.TABLE_DEFAULT_FILTER, "shop_order").conditionText("deleted_yn = 'N'").build(),
                cancelTerm(),
                rule(BusinessRuleType.TERM, "shop_order").term("결제대기 주문")
                        .conditionText("order_status = 'P1'").build());
        when(tableResolver.resolveRelevantTableNames(any())).thenReturn(List.of("shop_order"));

        // 길이(접두어 20 포함): TERM(취소) 20+5+10+28=63, FILTER 20+10+16=46, PERIOD 20+10+10=40,
        // TERM(결제대기) 20+7+10+19=56, JOIN 20+10+12=42. 상한 150 -> 63+46+40=149 까지, 나머지 2건 절단
        service(150).generateSql(new GenerateProjectSqlCommand(PROJECT_ID, "취소된 주문 목록")).blockLast();

        assertThat(step2Request().businessRules()).extracting(PromptBusinessRule::ruleId).containsExactly(4L, 3L, 2L);
        assertThat(output).containsPattern("업무 규칙 반영: projectId=1, selectedTables=\\[shop_order, shop_payment\\], "
                + "forcedTables=\\[shop_order\\], autoIncludedTables=\\[shop_payment\\], "
                + "injectedRules=3, skippedRules=0, truncatedRules=2");
        assertThat(output).doesNotContain("취소된 주문 목록").doesNotContain("deleted_yn").doesNotContain("C1");
    }
}
