import type { BusinessRule, BusinessRuleRequest, BusinessRuleType } from '../types/api'

export type RuleField =
  | 'term'
  | 'termAliases'
  | 'tableName'
  | 'columnName'
  | 'relatedTableName'
  | 'conditionText'
  | 'valueItems'
  | 'autoInclude'

interface RuleTypeSpec {
  label: string
  hint: string
  /** 화면에 보이는 입력 (순서 무관). 백엔드 BusinessRuleValidator 의 유형별 저장 필드와 같다 */
  fields: RuleField[]
  /** 항상 필수인 입력. TERM 의 조건(conditionText 또는 valueItems)처럼 조합 조건은 서버 검증에 맡긴다 */
  required: RuleField[]
}

export const RULE_TYPE_SPECS: Record<BusinessRuleType, RuleTypeSpec> = {
  TERM: {
    label: '용어',
    hint: '질문에 이 용어가 나오면 어떤 조건인지 알려 줍니다. 조건식이나 값 목록 중 하나가 필요합니다',
    fields: ['term', 'termAliases', 'tableName', 'columnName', 'conditionText', 'valueItems'],
    required: ['term', 'tableName'],
  },
  TABLE_DEFAULT_FILTER: {
    label: '테이블 기본 조건',
    hint: '이 테이블을 조회할 때 항상 붙이는 조건입니다',
    fields: ['tableName', 'conditionText'],
    required: ['tableName', 'conditionText'],
  },
  PERIOD_COLUMN: {
    label: '기간 기준 컬럼',
    hint: '기간 조건을 걸 때 기준으로 쓰는 컬럼입니다',
    fields: ['tableName', 'columnName'],
    required: ['tableName', 'columnName'],
  },
  JOIN_WITH: {
    label: '함께 쓰는 테이블',
    hint: '이 테이블을 조회할 때 함께 조인하는 테이블입니다',
    fields: ['tableName', 'relatedTableName', 'conditionText', 'autoInclude'],
    required: ['tableName', 'relatedTableName'],
  },
  COLUMN_VALUES: {
    label: '컬럼 값 목록',
    hint: '코드 값의 의미를 알려 줍니다',
    fields: ['tableName', 'columnName', 'valueItems'],
    required: ['tableName', 'columnName', 'valueItems'],
  },
}

export const RULE_TYPES = Object.keys(RULE_TYPE_SPECS) as BusinessRuleType[]

export function emptyRuleRequest(ruleType: BusinessRuleType = 'TERM'): BusinessRuleRequest {
  return {
    ruleType,
    term: null,
    termAliases: null,
    tableName: null,
    columnName: null,
    relatedTableName: null,
    conditionText: null,
    valueItems: [],
    autoInclude: false,
    description: null,
    enabled: true,
  }
}

export function toRuleRequest(rule: BusinessRule): BusinessRuleRequest {
  return {
    ruleType: rule.ruleType,
    term: rule.term,
    termAliases: rule.termAliases,
    tableName: rule.tableName,
    columnName: rule.columnName,
    relatedTableName: rule.relatedTableName,
    conditionText: rule.conditionText,
    valueItems: rule.valueItems ?? [],
    autoInclude: rule.autoInclude,
    description: rule.description,
    enabled: rule.enabled,
  }
}

/**
 * 선택한 유형에 보이지 않는 입력은 비워서 보낸다. 서버도 버리지만,
 * 유형을 바꾼 뒤 남은 값이 서버 검증(길이, 형식)에 걸리지 않도록 화면에서 먼저 정리한다.
 * 값 목록은 code 와 label 이 모두 빈 행을 뺀다.
 */
export function normalizeRuleRequest(draft: BusinessRuleRequest): BusinessRuleRequest {
  const fields = RULE_TYPE_SPECS[draft.ruleType].fields
  const keep = (field: RuleField) => fields.includes(field)
  const valueItems = keep('valueItems')
    ? draft.valueItems
        .filter((item) => item.code.trim() !== '' || (item.label ?? '').trim() !== '')
        .map((item) => ({ code: item.code, label: item.label && item.label.trim() !== '' ? item.label : null }))
    : []
  return {
    ...draft,
    term: keep('term') ? draft.term : null,
    termAliases: keep('termAliases') ? draft.termAliases : null,
    tableName: keep('tableName') ? draft.tableName : null,
    columnName: keep('columnName') ? draft.columnName : null,
    relatedTableName: keep('relatedTableName') ? draft.relatedTableName : null,
    conditionText: keep('conditionText') ? draft.conditionText : null,
    valueItems,
    autoInclude: keep('autoInclude') ? draft.autoInclude : false,
  }
}

/** targetStatus 가 OK 가 아닐 때 화면에 보이는 이유. OK 이면 null */
export function targetStatusReason(rule: BusinessRule): string | null {
  switch (rule.targetStatus) {
    case 'TABLE_MISSING':
      return `테이블이 현재 정의서에 없습니다: ${rule.tableName ?? '-'}`
    case 'COLUMN_MISSING':
      return `컬럼이 현재 정의서에 없습니다: ${rule.tableName ?? '-'}.${rule.columnName ?? '-'}`
    case 'RELATED_TABLE_MISSING':
      return `함께 쓰는 테이블이 현재 정의서에 없습니다: ${rule.relatedTableName ?? '-'}`
    default:
      return null
  }
}

export function ruleTarget(rule: BusinessRule): string {
  if (rule.ruleType === 'JOIN_WITH') return `${rule.tableName ?? '-'} + ${rule.relatedTableName ?? '-'}`
  if (rule.columnName) return `${rule.tableName ?? '-'}.${rule.columnName}`
  return rule.tableName ?? '-'
}

export function formatValueItems(rule: BusinessRule): string {
  return rule.valueItems.map((item) => (item.label ? `${item.code}=${item.label}` : item.code)).join(', ')
}
