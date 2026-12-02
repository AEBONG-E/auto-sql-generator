/**
 * 백엔드 DTO와 수동 동기화되는 타입 계약. 자동 codegen 파이프라인이 아직 없으므로
 * 백엔드 응답 형태가 바뀌면 아래 각 타입 옆 소스 경로를 먼저 확인해 갱신할 것.
 */

/** src/main/java/com/autoerd/domain/sql/model/SqlDialect.java */
export type SqlDialect = 'MSSQL' | 'MYSQL' | 'POSTGRESQL'

/** src/main/java/com/autoerd/controller/v1/ProjectController.java#toProjectResponse */
export interface Project {
  id: number
  projectKey: string
  projectName: string
  projectStatus: string
  description: string
  sqlDialect: SqlDialect
}

/** src/main/java/com/autoerd/controller/v1/MetadataImportController.java#listFiles */
export interface ProjectFile {
  id: number
  originalFilename: string
  sourceType: string
  importStatus: string
  tableCount: number
  columnCount: number
  relationCount: number
  uploadedAt: string
}

/** src/main/java/com/autoerd/dto/ErdResponse.java#ColumnInfo */
export interface ColumnInfo {
  ordinal: number
  columnName: string
  columnComment: string | null
  dataType: string
  columnType: string
  keyType: 'PRI' | 'MUL' | 'UNI' | 'NONE' | string
  nullable: boolean
  autoIncrement: boolean
  defaultValue: string | null
}

/** src/main/java/com/autoerd/dto/ErdResponse.java#TableInfo */
export interface TableInfo {
  tableName: string
  tableDescription: string | null
  columnCount: number
  columns: ColumnInfo[]
}

/** src/main/java/com/autoerd/dto/ErdResponse.java#RelationInfo */
export interface RelationInfo {
  fromTable: string
  fromColumn: string
  toTable: string
  relationType: string
}

/** src/main/java/com/autoerd/dto/ErdResponse.java#Stats */
export interface ErdStats {
  tableCount: number
  columnCount: number
  relationCount: number
}

/** src/main/java/com/autoerd/dto/ErdResponse.java */
export interface ErdResponse {
  stats: ErdStats
  tables: TableInfo[]
  relations: RelationInfo[]
  files: { filename: string; tableCount: number }[]
}

/** src/main/java/com/autoerd/exception/GlobalExceptionHandler.java */
export interface ApiErrorBody {
  error?: string
  message?: string
}

/** src/main/java/com/autoerd/domain/businessrule/model/BusinessRuleType.java */
export type BusinessRuleType =
  | 'TERM'
  | 'TABLE_DEFAULT_FILTER'
  | 'PERIOD_COLUMN'
  | 'JOIN_WITH'
  | 'COLUMN_VALUES'

/** src/main/java/com/autoerd/domain/businessrule/model/BusinessRuleTargetStatus.java */
export type BusinessRuleTargetStatus = 'OK' | 'TABLE_MISSING' | 'COLUMN_MISSING' | 'RELATED_TABLE_MISSING'

/** src/main/java/com/autoerd/application/businessrule/BusinessRuleValueItem.java */
export interface BusinessRuleValueItem {
  code: string
  label: string | null
}

/** src/main/java/com/autoerd/application/businessrule/BusinessRuleRequest.java (POST, PUT 공통) */
export interface BusinessRuleRequest {
  ruleType: BusinessRuleType
  term: string | null
  termAliases: string | null
  tableName: string | null
  columnName: string | null
  relatedTableName: string | null
  conditionText: string | null
  valueItems: BusinessRuleValueItem[]
  autoInclude: boolean
  description: string | null
  enabled: boolean
}

/** src/main/java/com/autoerd/application/businessrule/BusinessRuleResponse.java */
export interface BusinessRule extends BusinessRuleRequest {
  id: number
  targetStatus: BusinessRuleTargetStatus
  createdAt: string
  updatedAt: string
}

/** src/main/java/com/autoerd/application/businessrule/BusinessRulePreviewResponse.java */
export interface BusinessRulePreview {
  matchedTerms: { ruleId: number; term: string; matchedText: string; tableName: string }[]
  forcedTables: string[]
  autoIncludedTables: string[]
  selectedTables: string[]
  rules: BusinessRule[]
  skippedRuleCount: number
}

/** src/main/java/com/autoerd/application/businessrule/BusinessRuleImportAction.java */
export type BusinessRuleImportAction = 'CREATE' | 'SKIP_SAME' | 'CONFLICT'

/** src/main/java/com/autoerd/application/businessrule/BusinessRuleImportItem.java */
export interface BusinessRuleImportItem {
  line: number
  heading: string
  action: BusinessRuleImportAction
  /** SKIP_SAME, CONFLICT 이면 기존 규칙 ID. CREATE 이면 null */
  existingRuleId: number | null
  rule: BusinessRuleRequest
}

/**
 * src/main/java/com/autoerd/application/businessrule/BusinessRuleImportError.java
 * heading 은 첫 절 이전이면 null 이고, 100자를 넘으면 잘려 '...' 로 끝난다. 같은 heading 이 여러 절에 있을 수 있다.
 * key 는 제목에서 온 값, 값 목록 코드 행, 절 전체 오류면 null 이다.
 */
export interface BusinessRuleImportError {
  line: number
  heading: string | null
  key: string | null
  message: string
}

/** src/main/java/com/autoerd/application/businessrule/BusinessRuleImportPreviewResponse.java */
export interface BusinessRuleImportPreview {
  /** 파일의 규칙 절 수. 오류가 난 절도 센다 */
  totalSections: number
  items: BusinessRuleImportItem[]
  /** 행 순서, 최대 200건 */
  errors: BusinessRuleImportError[]
  errorsTruncated: boolean
  /** error 는 오류 건수(절 수가 아님, 200건으로 자르기 전 전체, 절 밖 오류 포함) */
  summary: { create: number; skipSame: number; conflict: number; error: number }
  limit: { current: number; max: number; afterImport: number; exceeded: boolean }
}

/** src/main/java/com/autoerd/application/businessrule/BusinessRuleImportResultResponse.java */
export interface BusinessRuleImportResult {
  created: number
  skippedSame: number
  conflict: number
  error: number
  createdRuleIds: number[]
  errors: BusinessRuleImportError[]
}
