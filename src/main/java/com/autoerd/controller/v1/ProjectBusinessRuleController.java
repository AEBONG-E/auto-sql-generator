package com.autoerd.controller.v1;

import com.autoerd.application.businessrule.BusinessRuleImportPreviewResponse;
import com.autoerd.application.businessrule.BusinessRuleImportRejectedException;
import com.autoerd.application.businessrule.BusinessRuleImportResultResponse;
import com.autoerd.application.businessrule.BusinessRuleImportService;
import com.autoerd.application.businessrule.BusinessRulePreviewRequest;
import com.autoerd.application.businessrule.BusinessRulePreviewResponse;
import com.autoerd.application.businessrule.BusinessRuleRequest;
import com.autoerd.application.businessrule.BusinessRuleResponse;
import com.autoerd.application.businessrule.BusinessRuleService;
import lombok.RequiredArgsConstructor;
import com.autoerd.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 프로젝트 업무 규칙 API (이슈 #24). 오류 응답은 기존과 같은 {"error": "..."} 형식이다.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/projects/{projectId}/business-rules")
@RequiredArgsConstructor
public class ProjectBusinessRuleController {

    private static final String TEMPLATE_FILENAME = "business-rules-template.md";
    private static final MediaType TEXT_MARKDOWN = new MediaType("text", "markdown", StandardCharsets.UTF_8);

    private final BusinessRuleService businessRuleService;
    private final BusinessRuleImportService businessRuleImportService;

    @GetMapping
    public List<BusinessRuleResponse> list(@PathVariable Long projectId,
                                           @RequestParam(required = false) String type,
                                           @RequestParam(required = false) String table) {
        return businessRuleService.list(projectId, type, table);
    }

    @GetMapping("/{ruleId}")
    public BusinessRuleResponse get(@PathVariable Long projectId, @PathVariable Long ruleId) {
        return businessRuleService.get(projectId, ruleId);
    }

    @PostMapping
    public ResponseEntity<BusinessRuleResponse> create(@PathVariable Long projectId,
                                                       @RequestBody BusinessRuleRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(businessRuleService.create(projectId, request));
    }

    @PutMapping("/{ruleId}")
    public BusinessRuleResponse update(@PathVariable Long projectId, @PathVariable Long ruleId,
                                       @RequestBody BusinessRuleRequest request) {
        return businessRuleService.update(projectId, ruleId, request);
    }

    @DeleteMapping("/{ruleId}")
    public ResponseEntity<Void> delete(@PathVariable Long projectId, @PathVariable Long ruleId) {
        businessRuleService.delete(projectId, ruleId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/preview")
    public BusinessRulePreviewResponse preview(@PathVariable Long projectId,
                                               @RequestBody BusinessRulePreviewRequest request) {
        return businessRuleService.preview(projectId, request);
    }

    /** Markdown 가져오기 미리보기 (이슈 #36). DB 는 바꾸지 않는다. */
    @PostMapping("/import/preview")
    public BusinessRuleImportPreviewResponse previewImport(@PathVariable Long projectId,
                                                           @RequestPart(value = "file", required = false)
                                                           MultipartFile file) {
        return businessRuleImportService.preview(projectId, filename(file), bytes(file));
    }

    /** Markdown 가져오기 확정 (이슈 #36). 파일을 다시 해석해 등록한다. allowPartial 은 true/false, 기본 false. */
    @PostMapping("/import")
    public ResponseEntity<BusinessRuleImportResultResponse> importRules(
            @PathVariable Long projectId,
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "allowPartial", required = false) String allowPartial) {
        boolean partial = parseAllowPartial(allowPartial);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(businessRuleImportService.confirm(projectId, filename(file), bytes(file), partial));
    }

    /** 양식 예시 내려받기 (이슈 #36 D7). */
    @GetMapping("/import/template")
    public ResponseEntity<byte[]> importTemplate(@PathVariable Long projectId) {
        return markdownAttachment(TEMPLATE_FILENAME, businessRuleImportService.template(projectId));
    }

    /** 현재 업무 규칙을 가져오기 양식 Markdown 으로 내려받기 (이슈 #36 D3). */
    @GetMapping("/export")
    public ResponseEntity<byte[]> exportRules(@PathVariable Long projectId) {
        return markdownAttachment("business-rules-" + projectId + ".md",
                businessRuleService.exportMarkdown(projectId));
    }

    private static ResponseEntity<byte[]> markdownAttachment(String filename, byte[] body) {
        return ResponseEntity.ok()
                .contentType(TEXT_MARKDOWN)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename).build().toString())
                .body(body);
    }

    private static String filename(MultipartFile file) {
        return file == null ? null : file.getOriginalFilename();
    }

    private static byte[] bytes(MultipartFile file) {
        if (file == null) {
            return null;
        }
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw AppException.badRequest("파일을 읽을 수 없습니다");
        }
    }

    private static boolean parseAllowPartial(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "true" -> true;
            case "false" -> false;
            default -> throw AppException.badRequest("allowPartial은 true 또는 false 여야 합니다");
        };
    }

    /** 오류/충돌이 있어 확정을 거절하면 {"error": ..., "preview": ...} 로 돌려준다 (설계 3.5). */
    @ExceptionHandler(BusinessRuleImportRejectedException.class)
    public ResponseEntity<Map<String, Object>> handleImportRejected(BusinessRuleImportRejectedException e) {
        log.warn("업무 규칙 가져오기 확정 거절: {}", e.getMessage());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", e.getMessage());
        body.put("preview", e.getPreview());
        return ResponseEntity.badRequest().body(body);
    }

    /** 본문 JSON 형식 오류(필드 타입 불일치 포함)는 이 API 에 한해 500 이 아닌 400 으로 돌려준다. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> handleUnreadable(HttpMessageNotReadableException e) {
        log.warn("업무 규칙 요청 본문 형식 오류");
        return ResponseEntity.badRequest().body(Map.of("error", "요청 본문 형식이 올바르지 않습니다"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.badRequest().body(Map.of("error", "경로 값 형식이 올바르지 않습니다: " + e.getName()));
    }
}
