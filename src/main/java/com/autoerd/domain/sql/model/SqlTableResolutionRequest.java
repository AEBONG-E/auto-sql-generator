package com.autoerd.domain.sql.model;

import java.util.List;
import java.util.Map;

/**
 * Step1 테이블 선별 요청.
 *
 * @param candidateTableNames        후보 테이블명 (LLM 응답 검증 기준)
 * @param candidateTableDescriptions 테이블명 -> 테이블 설명. 설명이 없는 테이블은 키가 없어도 된다
 * @param termHints                  질의에 들어 있는 업무 용어와 그 테이블 (이슈 #24). null 이면 빈 목록이고, 비어 있으면 프롬프트에 아무것도 붙지 않는다
 */
public record SqlTableResolutionRequest(
        Long projectId,
        String query,
        List<String> candidateTableNames,
        Map<String, String> candidateTableDescriptions,
        List<TermHint> termHints
) {

    public SqlTableResolutionRequest {
        candidateTableDescriptions = candidateTableDescriptions == null
                ? Map.of()
                : candidateTableDescriptions;
        termHints = termHints == null ? List.of() : List.copyOf(termHints);
    }

    public SqlTableResolutionRequest(Long projectId, String query, List<String> candidateTableNames,
                                     Map<String, String> candidateTableDescriptions) {
        this(projectId, query, candidateTableNames, candidateTableDescriptions, List.of());
    }

    public SqlTableResolutionRequest(Long projectId, String query, List<String> candidateTableNames) {
        this(projectId, query, candidateTableNames, Map.of());
    }

    /**
     * @param term      등록된 용어 (별칭으로 매칭되어도 용어를 쓴다)
     * @param tableName 용어 규칙의 대상 테이블 (후보 목록에 있는 표기)
     */
    public record TermHint(String term, String tableName) {
    }
}
