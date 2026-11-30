package com.autoerd.application.businessrule;

import java.util.List;

/**
 * 가져오기 확정 응답 (이슈 #36 설계 3.5, 5.1).
 *
 * @param error  오류 건수 (200건으로 자르기 전 전체). 절 밖 오류(첫 절 이전 항목행 등)도 센다.
 *               미리보기 summary.error 와 같은 값이다. allowPartial=true 일 때만 0 이 아닐 수 있다
 * @param errors 오류 목록. 최대 200건
 */
public record BusinessRuleImportResultResponse(
        int created,
        int skippedSame,
        int conflict,
        int error,
        List<Long> createdRuleIds,
        List<BusinessRuleImportError> errors
) {
    public BusinessRuleImportResultResponse {
        createdRuleIds = List.copyOf(createdRuleIds);
        errors = List.copyOf(errors);
    }
}
