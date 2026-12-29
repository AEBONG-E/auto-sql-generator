package com.autoerd.application.businessrule;

/**
 * 가져오기 오류 하나 (이슈 #36 설계 2.5, 3.4, 5.1). 규칙 절 하나에는 첫 오류 하나만 담는다.
 * 예외로 닫히지 않은 코드 펜스/HTML 주석 오류는 따로 더하므로 한 절에 최대 2건일 수 있다.
 *
 * @param line    오류 행 번호 (1부터)
 * @param heading 오류가 난 절의 제목 원문. 첫 절 이전이면 null
 * @param key     관련 양식 키 (예: "조건"). 제목에서 온 값, 값 목록 코드 행, 절 전체 오류면 null
 * @param message 오류 이유. 검증기 메시지는 원문 그대로다
 */
public record BusinessRuleImportError(int line, String heading, String key, String message) {
}
