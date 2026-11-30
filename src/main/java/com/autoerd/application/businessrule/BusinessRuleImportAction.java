package com.autoerd.application.businessrule;

/**
 * Markdown 가져오기에서 규칙 절 하나의 처리 (이슈 #36 설계 2.6, D1 d).
 */
public enum BusinessRuleImportAction {
    /** 새로 등록한다. */
    CREATE,
    /** 식별 키와 내용이 같은 규칙이 이미 있어 건너뛴다. */
    SKIP_SAME,
    /** 식별 키는 같고 내용이 달라 등록하지 않는다. */
    CONFLICT
}
