package com.autoerd.application.businessrule;

import com.autoerd.application.businessrule.BusinessRuleMarkdownParser.FieldLine;
import com.autoerd.application.businessrule.BusinessRuleMarkdownParser.ParseResult;
import com.autoerd.application.businessrule.BusinessRuleMarkdownParser.ParsedRule;
import com.autoerd.application.project.ProjectService;
import com.autoerd.exception.AppException;
import com.autoerd.infrastructure.persistence.jpa.entity.ProjectBusinessRuleEntity;
import com.autoerd.infrastructure.persistence.jpa.repository.ProjectBusinessRuleRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 지정 양식 Markdown 파일로 업무 규칙을 일괄 등록한다 (이슈 #36 설계 2.4~2.7, 3절).
 *
 * <p>미리보기와 확정은 같은 해석을 처음부터 다시 한다 (D6 b, 상태 보관 없음). 규칙마다 화면 등록과 같은
 * {@link BusinessRuleValidator#validate} 와 {@link BusinessRuleService#buildNew} 를 쓰고, 실패는 그 규칙의 오류로 바꾼다.
 * 저장하지 않고 검증만 하므로 트랜잭션에 rollback-only 표시가 생기지 않는다.
 *
 * <p>규칙 원문과 파일명은 로그에 남기지 않는다. 프로젝트 ID 와 건수만 남긴다 (설계 2.7).
 */
@Slf4j
@Service
public class BusinessRuleImportService {

    /** 응답에 담는 오류 최대 건수 (설계 1.1). */
    static final int MAX_ERRORS = 200;
    private static final String TEMPLATE_PATH = "business-rules/import-template.md";
    private static final List<String> EXTENSIONS = List.of(".md", ".markdown");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    /** 식별 키 구성 요소 구분자. 검증기가 줄바꿈을 막으므로 값과 겹치지 않는다. */
    private static final String KEY_SEPARATOR = "\n";

    /** resolveNames 메시지 앞부분 -> 요청 필드 (설계 2.5). 더 긴 문구를 먼저 본다. */
    private static final List<Map.Entry<String, String>> RESOLVE_MESSAGE_FIELDS = List.of(
            Map.entry("함께 쓰는 테이블을 찾을 수 없습니다", "relatedTableName"),
            Map.entry("테이블을 찾을 수 없습니다", "tableName"),
            Map.entry("컬럼을 찾을 수 없습니다", "columnName"));

    private final BusinessRuleService ruleService;
    private final ProjectService projectService;
    private final ProjectBusinessRuleRepository ruleRepository;
    private final long maxFileBytes;

    public BusinessRuleImportService(BusinessRuleService ruleService,
                                     ProjectService projectService,
                                     ProjectBusinessRuleRepository ruleRepository,
                                     @Value("${app.business-rules.import.max-file-bytes:1048576}") long maxFileBytes) {
        this.ruleService = ruleService;
        this.projectService = projectService;
        this.ruleRepository = ruleRepository;
        this.maxFileBytes = maxFileBytes;
    }

    /**
     * 파일을 해석/검증해 등록 대상, 건너뜀, 충돌, 오류를 돌려준다. DB 는 바꾸지 않는다.
     *
     * @param filename 원래 파일 이름 (확장자 확인용, 로그에 남기지 않는다)
     * @param content  파일 바이트. 파일이 없으면 null
     */
    @Transactional(readOnly = true)
    public BusinessRuleImportPreviewResponse preview(Long projectId, String filename, byte[] content) {
        BusinessRuleImportPreviewResponse preview = analyze(projectId, filename, content).preview();
        BusinessRuleImportPreviewResponse.Summary s = preview.summary();
        log.info("업무 규칙 가져오기 미리보기: projectId={}, sections={}, create={}, skip={}, conflict={}, errors={}",
                projectId, preview.totalSections(), s.create(), s.skipSame(), s.conflict(), s.error());
        return preview;
    }

    /**
     * 파일을 다시 해석/검증하고 등록 대상(CREATE)을 한 트랜잭션으로 저장한다 (설계 3.2, D2 c).
     * 오류나 충돌이 있으면 allowPartial 이 true 일 때만 나머지를 등록한다. 상한을 넘으면 등록하지 않는다.
     */
    @Transactional
    public BusinessRuleImportResultResponse confirm(Long projectId, String filename, byte[] content,
                                                    boolean allowPartial) {
        Analysis analysis = analyze(projectId, filename, content);
        BusinessRuleImportPreviewResponse preview = analysis.preview();
        BusinessRuleImportPreviewResponse.Summary s = preview.summary();
        if (!allowPartial && (s.error() > 0 || s.conflict() > 0)) {
            throw new BusinessRuleImportRejectedException(
                    "오류 " + s.error() + "건, 충돌 " + s.conflict() + "건이 있어 등록하지 않았습니다", preview);
        }
        BusinessRuleImportPreviewResponse.Limit limit = preview.limit();
        if (limit.exceeded()) {
            throw AppException.badRequest("업무 규칙은 프로젝트당 " + limit.max() + "개까지 등록할 수 있습니다 (현재 "
                    + limit.current() + "개, 등록 대상 " + s.create() + "개)");
        }
        List<Long> createdIds = ruleRepository.saveAll(analysis.toCreate()).stream()
                .map(ProjectBusinessRuleEntity::getId)
                .toList();
        log.info("업무 규칙 가져오기 등록: projectId={}, created={}, skipped={}", projectId, createdIds.size(), s.skipSame());
        return new BusinessRuleImportResultResponse(createdIds.size(), s.skipSame(), s.conflict(), s.error(),
                createdIds, preview.errors());
    }

    /** 양식 예시 파일 (설계 1.5, D7). 미리보기 테스트와 같은 파일이다. */
    @Transactional(readOnly = true)
    public byte[] template(Long projectId) {
        projectService.getProject(projectId);
        try (InputStream in = new ClassPathResource(TEMPLATE_PATH).getInputStream()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("업무 규칙 양식 예시를 읽을 수 없습니다", e);
        }
    }

    private record Analysis(BusinessRuleImportPreviewResponse preview, List<ProjectBusinessRuleEntity> toCreate) {
    }

    private Analysis analyze(Long projectId, String filename, byte[] content) {
        projectService.getProject(projectId);
        ParseResult parsed = BusinessRuleMarkdownParser.parse(decode(filename, content));
        int max = ruleService.maxRulesPerProject();
        if (parsed.sectionCount() == 0) {
            throw AppException.badRequest("규칙 절(## 유형: 대상)이 없습니다");
        }
        if (parsed.sectionCount() > max) {
            throw AppException.badRequest("규칙 절은 최대 " + max + "개까지 가져올 수 있습니다 (파일 "
                    + parsed.sectionCount() + "개)");
        }

        MetadataNameIndex index = ruleService.currentIndex(projectId);
        List<ProjectBusinessRuleEntity> existing = ruleRepository.findAllByProjectIdAndIsDeletedFalseOrderByIdAsc(projectId);
        Map<String, List<ProjectBusinessRuleEntity>> existingByKey = new LinkedHashMap<>();
        for (ProjectBusinessRuleEntity rule : existing) {
            existingByKey.computeIfAbsent(identityKey(rule), k -> new ArrayList<>()).add(rule);
        }

        List<BusinessRuleImportError> errors = new ArrayList<>(parsed.errors().stream()
                .map(e -> new BusinessRuleImportError(e.line(), e.heading(), e.key(), e.message()))
                .toList());
        List<BusinessRuleImportItem> items = new ArrayList<>();
        List<ProjectBusinessRuleEntity> toCreate = new ArrayList<>();
        Map<String, Integer> firstLineByKey = new HashMap<>();
        int skipSame = 0;
        int conflict = 0;

        for (ParsedRule rule : parsed.rules()) {
            BusinessRuleDraft draft;
            ProjectBusinessRuleEntity entity;
            try {
                draft = BusinessRuleValidator.validate(rule.request());
                entity = ruleService.buildNew(projectId, draft, index);
            } catch (AppException e) {
                errors.add(locate(rule, e.getMessage()));
                continue;
            }
            String key = identityKey(entity);
            Integer firstLine = firstLineByKey.putIfAbsent(key, rule.line());
            if (firstLine != null) {
                errors.add(new BusinessRuleImportError(rule.line(), rule.headingText(), null,
                        "같은 파일 안에 같은 규칙이 이미 있습니다 (" + firstLine + "행)"));
                continue;
            }
            List<ProjectBusinessRuleEntity> sameKey = existingByKey.getOrDefault(key, List.of());
            BusinessRuleImportAction action;
            Long existingId = null;
            if (sameKey.isEmpty()) {
                action = BusinessRuleImportAction.CREATE;
                toCreate.add(entity);
            } else {
                Optional<ProjectBusinessRuleEntity> same = sameKey.stream()
                        .filter(e -> sameContent(e, entity))
                        .findFirst();
                action = same.isPresent() ? BusinessRuleImportAction.SKIP_SAME : BusinessRuleImportAction.CONFLICT;
                existingId = same.orElse(sameKey.get(0)).getId();
                if (same.isPresent()) {
                    skipSame++;
                } else {
                    conflict++;
                }
            }
            items.add(new BusinessRuleImportItem(rule.line(), rule.headingText(), action, existingId,
                    toView(entity, draft)));
        }

        errors.sort(Comparator.comparingInt(BusinessRuleImportError::line));
        boolean truncated = errors.size() > MAX_ERRORS;
        List<BusinessRuleImportError> shown = truncated ? errors.subList(0, MAX_ERRORS) : errors;
        int afterImport = existing.size() + toCreate.size();
        BusinessRuleImportPreviewResponse preview = new BusinessRuleImportPreviewResponse(
                parsed.sectionCount(), items, shown, truncated,
                new BusinessRuleImportPreviewResponse.Summary(toCreate.size(), skipSame, conflict, errors.size()),
                new BusinessRuleImportPreviewResponse.Limit(existing.size(), max, afterImport, afterImport > max));
        return new Analysis(preview, List.copyOf(toCreate));
    }

    /** 확장자, 빈 파일, 크기, UTF-8 을 확인하고 문자열로 바꾼다 (설계 1.1). BOM 은 파서가 뗀다. */
    private String decode(String filename, byte[] content) {
        if (content == null) {
            throw AppException.badRequest("파일이 필요합니다");
        }
        if (!hasMarkdownExtension(filename)) {
            throw AppException.badRequest("Markdown 파일(.md, .markdown)만 올릴 수 있습니다");
        }
        if (content.length == 0) {
            throw AppException.badRequest("빈 파일입니다");
        }
        if (content.length > maxFileBytes) {
            throw AppException.badRequest("파일 크기는 " + maxFileBytes + "바이트를 넘을 수 없습니다");
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content))
                    .toString();
        } catch (CharacterCodingException e) {
            throw AppException.badRequest("UTF-8 로 인코딩된 파일만 올릴 수 있습니다");
        }
    }

    private static boolean hasMarkdownExtension(String filename) {
        if (filename == null) {
            return false;
        }
        String lower = filename.trim().toLowerCase(Locale.ROOT);
        return EXTENSIONS.stream().anyMatch(lower::endsWith);
    }

    /**
     * 검증 오류 메시지를 행 번호와 양식 키에 대응시킨다 (설계 2.5). 대응되지 않으면 절 제목 행이다.
     */
    private static BusinessRuleImportError locate(ParsedRule rule, String message) {
        FieldLine field = fieldFor(rule.fieldLines(), message);
        return field == null
                ? new BusinessRuleImportError(rule.line(), rule.headingText(), null, message)
                : new BusinessRuleImportError(field.line(), rule.headingText(), field.key(), message);
    }

    static FieldLine fieldFor(Map<String, FieldLine> fieldLines, String message) {
        if (message == null) {
            return null;
        }
        for (Map.Entry<String, String> entry : RESOLVE_MESSAGE_FIELDS) {
            if (message.startsWith(entry.getKey())) {
                return fieldLines.get(entry.getValue());
            }
        }
        FieldLine best = null;
        int bestLength = -1;
        for (Map.Entry<String, FieldLine> entry : fieldLines.entrySet()) {
            String field = entry.getKey();
            if (field.length() > bestLength && startsWithField(message, field)) {
                best = entry.getValue();
                bestLength = field.length();
            }
        }
        return best;
    }

    /**
     * 메시지가 필드 이름으로 시작하고 바로 뒤 글자가 이름의 일부(ASCII 영문자/숫자, '_', '[')가 아니면 true.
     * "term" 이 "termAliases..." 에 걸리지 않게 한다. 값 항목은 "valueItems[1]" 처럼 ']' 까지 비교하므로
     * "valueItems[10]..." 과 구분된다 (QA N2).
     */
    private static boolean startsWithField(String message, String field) {
        if (!message.startsWith(field)) {
            return false;
        }
        if (message.length() == field.length()) {
            return true;
        }
        char next = message.charAt(field.length());
        boolean asciiNamePart = next < 128 && (Character.isLetterOrDigit(next) || next == '_' || next == '[');
        return !asciiNamePart;
    }

    /** 같은 규칙 판단의 식별 키 (설계 2.6, D4 b). 이름은 대소문자를 무시한다. */
    static String identityKey(ProjectBusinessRuleEntity rule) {
        String type = rule.getRuleType().name();
        String table = nameKey(rule.getTableName());
        String detail = switch (rule.getRuleType()) {
            case TERM -> nameKey(rule.getTerm());
            case TABLE_DEFAULT_FILTER -> collapseSpaces(rule.getConditionText());
            case PERIOD_COLUMN, COLUMN_VALUES -> nameKey(rule.getColumnName());
            case JOIN_WITH -> nameKey(rule.getRelatedTableName());
        };
        return type + KEY_SEPARATOR + table + KEY_SEPARATOR + detail;
    }

    /** 저장될 내용이 같은지 (유형, 이름, 조건, 별칭, 값 목록, 자동 포함, 설명, 사용 여부). */
    private static boolean sameContent(ProjectBusinessRuleEntity a, ProjectBusinessRuleEntity b) {
        return a.getRuleType() == b.getRuleType()
                && Objects.equals(a.getTerm(), b.getTerm())
                && Objects.equals(a.getTermAliases(), b.getTermAliases())
                && nameKey(a.getTableName()).equals(nameKey(b.getTableName()))
                && nameKey(a.getColumnName()).equals(nameKey(b.getColumnName()))
                && nameKey(a.getRelatedTableName()).equals(nameKey(b.getRelatedTableName()))
                && Objects.equals(a.getConditionText(), b.getConditionText())
                && Objects.equals(a.getValueItemsJson(), b.getValueItemsJson())
                && Boolean.TRUE.equals(a.getAutoInclude()) == Boolean.TRUE.equals(b.getAutoInclude())
                && Objects.equals(a.getDescription(), b.getDescription())
                && Boolean.TRUE.equals(a.getIsEnabled()) == Boolean.TRUE.equals(b.getIsEnabled());
    }

    private static String nameKey(String name) {
        return name == null ? "" : MetadataNameIndex.key(name);
    }

    private static String collapseSpaces(String text) {
        return text == null ? "" : SPACES.matcher(text.trim()).replaceAll(" ");
    }

    /** 등록될 그대로의 값 (설계 3.4 rule). */
    private static BusinessRuleRequest toView(ProjectBusinessRuleEntity e, BusinessRuleDraft draft) {
        return new BusinessRuleRequest(e.getRuleType().name(), e.getTerm(), e.getTermAliases(), e.getTableName(),
                e.getColumnName(), e.getRelatedTableName(), e.getConditionText(), draft.valueItems(),
                Boolean.TRUE.equals(e.getAutoInclude()), e.getDescription(), Boolean.TRUE.equals(e.getIsEnabled()));
    }
}
