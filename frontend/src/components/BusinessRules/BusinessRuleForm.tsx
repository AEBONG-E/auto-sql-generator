import { useMemo, useState } from 'react'
import { Modal } from '../common/Modal'
import { RULE_TYPES, RULE_TYPE_SPECS, normalizeRuleRequest, type RuleField } from '../../lib/businessRule'
import type { BusinessRuleRequest, BusinessRuleType, TableInfo } from '../../types/api'

interface BusinessRuleFormProps {
  title: string
  initial: BusinessRuleRequest
  /** 수정이면 유형을 바꾸지 않는다 (유형이 다른 규칙은 새로 등록) */
  isEdit: boolean
  tables: TableInfo[]
  onClose: () => void
  onSubmit: (request: BusinessRuleRequest) => Promise<void>
}

interface NameSelectProps {
  id: string
  value: string | null
  options: string[]
  placeholder: string
  disabled?: boolean
  onChange: (value: string | null) => void
}

/**
 * ERD 응답의 이름만 고르게 한다. 재업로드로 사라진 대상을 가진 규칙을 수정할 때는
 * 현재 값을 '정의서에 없음' 으로 표시해 그대로 둘 수 있게 한다 (서버는 바뀐 이름만 검사).
 */
function NameSelect({ id, value, options, placeholder, disabled, onChange }: NameSelectProps) {
  const missing = value !== null && value !== '' && !options.includes(value)
  return (
    <select
      id={id}
      className="input"
      value={value ?? ''}
      disabled={disabled}
      onChange={(e) => onChange(e.target.value === '' ? null : e.target.value)}
    >
      <option value="">{placeholder}</option>
      {missing && <option value={value}>{value} (정의서에 없음)</option>}
      {options.map((name) => (
        <option key={name} value={name}>
          {name}
        </option>
      ))}
    </select>
  )
}

export function BusinessRuleForm({ title, initial, isEdit, tables, onClose, onSubmit }: BusinessRuleFormProps) {
  const [draft, setDraft] = useState<BusinessRuleRequest>(initial)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const spec = RULE_TYPE_SPECS[draft.ruleType]
  const has = (field: RuleField) => spec.fields.includes(field)
  const mark = (field: RuleField) => (spec.required.includes(field) ? ' *' : '')

  const tableNames = useMemo(() => tables.map((t) => t.tableName), [tables])
  const columnNames = useMemo(() => {
    const table = tables.find((t) => t.tableName === draft.tableName)
    return table ? table.columns.map((c) => c.columnName) : []
  }, [tables, draft.tableName])

  const set = <K extends keyof BusinessRuleRequest>(key: K, value: BusinessRuleRequest[K]) =>
    setDraft((prev) => ({ ...prev, [key]: value }))

  const setText = (key: 'term' | 'termAliases' | 'conditionText' | 'description', value: string) =>
    set(key, value === '' ? null : value)

  const changeTable = (tableName: string | null) =>
    setDraft((prev) => ({ ...prev, tableName, columnName: null }))

  const setValueItem = (index: number, key: 'code' | 'label', value: string) =>
    setDraft((prev) => ({
      ...prev,
      valueItems: prev.valueItems.map((item, i) => (i === index ? { ...item, [key]: value } : item)),
    }))

  const addValueItem = () =>
    setDraft((prev) => ({ ...prev, valueItems: [...prev.valueItems, { code: '', label: '' }] }))

  const removeValueItem = (index: number) =>
    setDraft((prev) => ({ ...prev, valueItems: prev.valueItems.filter((_, i) => i !== index) }))

  const submit = async () => {
    setSubmitting(true)
    setError(null)
    try {
      await onSubmit(normalizeRuleRequest(draft))
    } catch (err) {
      // 서버 검증 문구를 그대로 보여 준다 (토스트는 호출한 쪽에서 띄운다)
      setError(err instanceof Error ? err.message : '저장하지 못했습니다')
      setSubmitting(false)
    }
  }

  return (
    <Modal title={title} onClose={onClose} className="rule-form-dialog">
      <div className="rule-form scroll-thin">
        <div className="rule-form-field">
          <label htmlFor="rule-type">유형 *</label>
          <select
            id="rule-type"
            className="input"
            value={draft.ruleType}
            disabled={isEdit}
            onChange={(e) => set('ruleType', e.target.value as BusinessRuleType)}
          >
            {RULE_TYPES.map((type) => (
              <option key={type} value={type}>
                {RULE_TYPE_SPECS[type].label}
              </option>
            ))}
          </select>
          <div className="rule-form-hint">{spec.hint}</div>
        </div>

        {has('term') && (
          <div className="rule-form-field">
            <label htmlFor="rule-term">용어{mark('term')}</label>
            <input
              id="rule-term"
              className="input"
              value={draft.term ?? ''}
              placeholder="예) 취소 주문"
              onChange={(e) => setText('term', e.target.value)}
            />
          </div>
        )}

        {has('termAliases') && (
          <div className="rule-form-field">
            <label htmlFor="rule-term-aliases">비슷한 표현</label>
            <input
              id="rule-term-aliases"
              className="input"
              value={draft.termAliases ?? ''}
              placeholder="쉼표로 구분. 예) 취소된 주문, 주문 취소"
              onChange={(e) => setText('termAliases', e.target.value)}
            />
          </div>
        )}

        <div className="rule-form-row">
          {has('tableName') && (
            <div className="rule-form-field">
              <label htmlFor="rule-table">테이블{mark('tableName')}</label>
              <NameSelect
                id="rule-table"
                value={draft.tableName}
                options={tableNames}
                placeholder="테이블 선택"
                onChange={changeTable}
              />
            </div>
          )}

          {has('columnName') && (
            <div className="rule-form-field">
              <label htmlFor="rule-column">
                컬럼{mark('columnName')}
                {draft.ruleType === 'TERM' && <span className="rule-form-label-note"> (값 목록을 쓰면 필수)</span>}
              </label>
              <NameSelect
                id="rule-column"
                value={draft.columnName}
                options={columnNames}
                placeholder={draft.tableName ? '컬럼 선택' : '테이블을 먼저 선택'}
                disabled={!draft.tableName}
                onChange={(v) => set('columnName', v)}
              />
            </div>
          )}

          {has('relatedTableName') && (
            <div className="rule-form-field">
              <label htmlFor="rule-related-table">함께 쓰는 테이블{mark('relatedTableName')}</label>
              <NameSelect
                id="rule-related-table"
                value={draft.relatedTableName}
                options={tableNames.filter((name) => name !== draft.tableName)}
                placeholder="테이블 선택"
                onChange={(v) => set('relatedTableName', v)}
              />
            </div>
          )}
        </div>

        {has('conditionText') && (
          <div className="rule-form-field">
            <label htmlFor="rule-condition">
              {draft.ruleType === 'JOIN_WITH' ? '조인 조건' : '조건식'}
              {mark('conditionText')}
            </label>
            <input
              id="rule-condition"
              className="input rule-form-mono"
              value={draft.conditionText ?? ''}
              placeholder={
                draft.ruleType === 'JOIN_WITH'
                  ? '예) shop_order.order_id = shop_payment.order_id'
                  : "예) order_status IN ('C1', 'C2')"
              }
              onChange={(e) => setText('conditionText', e.target.value)}
            />
          </div>
        )}

        {has('autoInclude') && (
          <label className="rule-form-check">
            <input
              type="checkbox"
              checked={draft.autoInclude}
              onChange={(e) => set('autoInclude', e.target.checked)}
            />
            질문에 이 테이블이 쓰이면 함께 쓰는 테이블도 자동으로 포함
          </label>
        )}

        {has('valueItems') && (
          <div className="rule-form-field">
            <span className="rule-form-label">값 목록{mark('valueItems')}</span>
            {draft.valueItems.length === 0 && <div className="rule-form-hint">등록된 값이 없습니다</div>}
            {draft.valueItems.map((item, index) => (
              <div className="rule-value-row" key={index}>
                <input
                  className="input rule-form-mono"
                  aria-label={`값 ${index + 1} 코드`}
                  value={item.code}
                  placeholder="코드"
                  onChange={(e) => setValueItem(index, 'code', e.target.value)}
                />
                <input
                  className="input"
                  aria-label={`값 ${index + 1} 의미`}
                  value={item.label ?? ''}
                  placeholder="의미"
                  onChange={(e) => setValueItem(index, 'label', e.target.value)}
                />
                <button
                  type="button"
                  className="btn btn-ghost btn-xs"
                  aria-label={`값 ${index + 1} 삭제`}
                  onClick={() => removeValueItem(index)}
                >
                  삭제
                </button>
              </div>
            ))}
            <button type="button" className="btn btn-outline btn-xs rule-value-add" onClick={addValueItem}>
              + 값 추가
            </button>
          </div>
        )}

        <div className="rule-form-field">
          <label htmlFor="rule-description">설명</label>
          <input
            id="rule-description"
            className="input"
            value={draft.description ?? ''}
            placeholder="선택"
            onChange={(e) => setText('description', e.target.value)}
          />
        </div>

        <label className="rule-form-check">
          <input type="checkbox" checked={draft.enabled} onChange={(e) => set('enabled', e.target.checked)} />
          사용
        </label>
      </div>

      {error && (
        <div className="rule-form-error" role="alert">
          {error}
        </div>
      )}

      <div className="rule-form-actions">
        <button className="btn btn-outline" onClick={onClose} disabled={submitting}>
          취소
        </button>
        <button className="btn btn-primary" onClick={submit} disabled={submitting}>
          {submitting ? '저장 중...' : '저장'}
        </button>
      </div>
    </Modal>
  )
}
