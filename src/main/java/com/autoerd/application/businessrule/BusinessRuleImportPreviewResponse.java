package com.autoerd.application.businessrule;

import java.util.List;

/**
 * 가져오기 미리보기 응답 (이슈 #36 설계 3.4, 5.1).
 *
 * @param totalSections   파일의 규칙 절("## ") 수. 오류가 난 절도 센다
 * @param errors          행 순서. 최대 200건이고 넘으면 errorsTruncated 가 true 다
 * @param summary         처리별 건수. error 는 오류 건수 (200건으로 자르기 전 전체, 절 밖 오류 포함)다
 */
public record BusinessRuleImportPreviewResponse(
        int totalSections,
        List<BusinessRuleImportItem> items,
        List<BusinessRuleImportError> errors,
        boolean errorsTruncated,
        Summary summary,
        Limit limit
) {
    public BusinessRuleImportPreviewResponse {
        items = List.copyOf(items);
        errors = List.copyOf(errors);
    }

    /**
     * @param error 오류 건수 (200건으로 자르기 전 전체). 절 밖 오류도 세므로 오류 절 수와 다를 수 있다
     */
    public record Summary(int create, int skipSame, int conflict, int error) {
    }

    /**
     * @param current     삭제되지 않은 현재 규칙 수 (비활성 포함)
     * @param max         프로젝트당 상한
     * @param afterImport current + 등록 대상(CREATE) 수
     * @param exceeded    afterImport 가 max 를 넘으면 true. 확정이 거절된다
     */
    public record Limit(int current, int max, int afterImport, boolean exceeded) {
    }
}
