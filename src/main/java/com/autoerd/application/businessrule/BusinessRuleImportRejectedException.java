package com.autoerd.application.businessrule;

import com.autoerd.exception.AppException;
import org.springframework.http.HttpStatus;

/**
 * allowPartial 없이 확정했는데 오류나 충돌이 있어 거절할 때 (이슈 #36 설계 3.5). 400 이고 등록은 0건이다.
 * 응답 본문은 {"error": 메시지, "preview": 미리보기} 이다. 메시지에는 건수만 담고 규칙 원문은 담지 않는다.
 */
public class BusinessRuleImportRejectedException extends AppException {

    private final transient BusinessRuleImportPreviewResponse preview;

    public BusinessRuleImportRejectedException(String message, BusinessRuleImportPreviewResponse preview) {
        super(message, HttpStatus.BAD_REQUEST);
        this.preview = preview;
    }

    public BusinessRuleImportPreviewResponse getPreview() {
        return preview;
    }
}
