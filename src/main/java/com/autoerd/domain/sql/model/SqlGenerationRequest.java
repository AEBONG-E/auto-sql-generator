package com.autoerd.domain.sql.model;

import java.util.List;

/**
 * Step2 SQL 생성 요청.
 *
 * @param businessRules Step2 에 넣을 프로젝트 업무 규칙 (이슈 #24). null 이면 빈 목록. 정렬/절단 보장은 {@link PromptBusinessRule} 참고
 */
public record SqlGenerationRequest(
        Long projectId,
        String query,
        SqlMetadataSnapshot metadataSnapshot,
        List<PromptBusinessRule> businessRules
) {

    public SqlGenerationRequest {
        businessRules = businessRules == null ? List.of() : List.copyOf(businessRules);
    }

    /** 업무 규칙 없이 만든다 (기존 호출 호환). */
    public SqlGenerationRequest(Long projectId, String query, SqlMetadataSnapshot metadataSnapshot) {
        this(projectId, query, metadataSnapshot, List.of());
    }
}
