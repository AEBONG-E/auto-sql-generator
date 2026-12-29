import { useCallback, useEffect, useState } from 'react'
import * as rulesApi from '../../api/businessRules'
import * as erdApi from '../../api/erd'
import { ApiError } from '../../api/http'
import { useToast } from '../../hooks/useToast'
import {
  RULE_TYPES,
  RULE_TYPE_SPECS,
  emptyRuleRequest,
  formatValueItems,
  ruleTarget,
  targetStatusReason,
  toRuleRequest,
} from '../../lib/businessRule'
import type {
  BusinessRule,
  BusinessRuleImportResult,
  BusinessRuleRequest,
  BusinessRuleType,
  ProjectFile,
  TableInfo,
} from '../../types/api'
import { Modal } from '../common/Modal'
import { Spinner } from '../common/Spinner'
import { BusinessRuleForm } from './BusinessRuleForm'
import { BusinessRuleImport } from './BusinessRuleImport'
import './business-rules.css'

interface BusinessRulesProps {
  projectId: number
  /** 정의서가 바뀌면(업로드, 삭제) 테이블 목록과 targetStatus 를 다시 읽기 위한 값 */
  files: ProjectFile[]
}

type FormState = { mode: 'create' } | { mode: 'edit'; rule: BusinessRule } | null

function errorMessage(err: unknown, fallback: string): string {
  return err instanceof ApiError ? err.message : fallback
}

function RuleContent({ rule }: { rule: BusinessRule }) {
  const values = formatValueItems(rule)
  return (
    <div className="rule-content">
      {rule.term && (
        <div>
          <span className="rule-term">{rule.term}</span>
          {rule.termAliases && <span className="rule-muted"> ({rule.termAliases})</span>}
        </div>
      )}
      {rule.conditionText && <div className="rule-mono">{rule.conditionText}</div>}
      {values && <div className="rule-mono">{values}</div>}
      {rule.ruleType === 'JOIN_WITH' && rule.autoInclude && <div className="rule-muted">자동 포함</div>}
      {rule.description && <div className="rule-muted">{rule.description}</div>}
    </div>
  )
}

/** 내보낼 규칙이 없으면 숨긴다. ruleCount 는 유형 필터와 무관한 프로젝트 전체 규칙 수다 */
export function BusinessRuleExportLink({ projectId, ruleCount }: { projectId: number; ruleCount: number }) {
  if (ruleCount === 0) return null
  return (
    <a className="btn btn-outline business-rules-export" href={rulesApi.businessRuleExportUrl(projectId)} download>
      Markdown 내보내기
    </a>
  )
}

export function BusinessRules({ projectId, files }: BusinessRulesProps) {
  const { showToast } = useToast()
  const [rules, setRules] = useState<BusinessRule[]>([])
  const [tables, setTables] = useState<TableInfo[]>([])
  const [loading, setLoading] = useState(true)
  const [typeFilter, setTypeFilter] = useState<BusinessRuleType | ''>('')
  const [form, setForm] = useState<FormState>(null)
  const [deleting, setDeleting] = useState<BusinessRule | null>(null)
  const [busyRuleId, setBusyRuleId] = useState<number | null>(null)
  const [importing, setImporting] = useState(false)

  const loadRules = useCallback(async () => {
    try {
      setRules(await rulesApi.listBusinessRules(projectId))
    } catch (err) {
      showToast(errorMessage(err, '업무 규칙 목록을 불러오지 못했습니다'), 'error')
    }
  }, [projectId, showToast])

  // 테이블/컬럼 선택지는 필터 없는 전체 ERD 응답에서 가져온다 (ERD 탭의 테이블 필터와 무관)
  useEffect(() => {
    let cancelled = false
    setLoading(true)
    Promise.all([rulesApi.listBusinessRules(projectId), erdApi.getErd(projectId)])
      .then(([list, erd]) => {
        if (cancelled) return
        setRules(list)
        setTables(erd.tables)
      })
      .catch((err) => {
        if (!cancelled) showToast(errorMessage(err, '업무 규칙 목록을 불러오지 못했습니다'), 'error')
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [projectId, files, showToast])

  // Modal 은 onClose 가 바뀌면 포커스를 처음 입력으로 옮기므로 참조를 고정한다
  const closeForm = useCallback(() => setForm(null), [])
  const closeDelete = useCallback(() => setDeleting(null), [])
  const closeImport = useCallback(() => setImporting(false), [])

  // 가져오기 확정 후 결과는 모달에 남겨 두고 목록만 다시 읽는다
  const onImported = useCallback(
    (result: BusinessRuleImportResult) => {
      showToast(`업무 규칙 ${result.created}건을 가져왔습니다`, 'success')
      void loadRules()
    },
    [loadRules, showToast],
  )

  const submitForm = async (request: BusinessRuleRequest) => {
    if (!form) return
    try {
      if (form.mode === 'create') {
        await rulesApi.createBusinessRule(projectId, request)
        showToast('업무 규칙을 등록했습니다', 'success')
      } else {
        await rulesApi.updateBusinessRule(projectId, form.rule.id, request)
        showToast('업무 규칙을 수정했습니다', 'success')
      }
    } catch (err) {
      showToast(errorMessage(err, '업무 규칙을 저장하지 못했습니다'), 'error')
      throw err
    }
    setForm(null)
    await loadRules()
  }

  const toggleEnabled = async (rule: BusinessRule) => {
    setBusyRuleId(rule.id)
    try {
      await rulesApi.updateBusinessRule(projectId, rule.id, { ...toRuleRequest(rule), enabled: !rule.enabled })
      showToast(rule.enabled ? '규칙을 사용하지 않도록 바꿨습니다' : '규칙을 사용하도록 바꿨습니다', 'success')
      await loadRules()
    } catch (err) {
      showToast(errorMessage(err, '사용 여부를 바꾸지 못했습니다'), 'error')
    } finally {
      setBusyRuleId(null)
    }
  }

  const confirmDelete = async () => {
    if (!deleting) return
    const target = deleting
    setBusyRuleId(target.id)
    try {
      await rulesApi.deleteBusinessRule(projectId, target.id)
      showToast('업무 규칙을 삭제했습니다', 'success')
      setDeleting(null)
      await loadRules()
    } catch (err) {
      showToast(errorMessage(err, '업무 규칙을 삭제하지 못했습니다'), 'error')
    } finally {
      setBusyRuleId(null)
    }
  }

  const visibleRules = typeFilter ? rules.filter((r) => r.ruleType === typeFilter) : rules
  const inactiveCount = rules.filter((r) => r.targetStatus !== 'OK').length

  const renderStatus = (rule: BusinessRule) => {
    const reason = targetStatusReason(rule)
    if (reason) {
      return (
        <div className="rule-status rule-status-missing">
          <span className="rule-status-label">적용되지 않음</span>
          <span className="rule-status-reason">{reason}</span>
        </div>
      )
    }
    return rule.enabled ? (
      <span className="rule-status rule-status-ok">적용</span>
    ) : (
      <span className="rule-status rule-muted">사용 안 함</span>
    )
  }

  const renderBody = () => {
    if (loading) {
      return (
        <div className="business-rules-empty">
          <Spinner />
        </div>
      )
    }
    if (visibleRules.length === 0) {
      return (
        <div className="business-rules-empty">
          {rules.length === 0
            ? '등록된 업무 규칙이 없습니다. 정의서만으로 알 수 없는 용어, 기본 조건, 기간 기준 컬럼 등을 등록하세요'
            : '선택한 유형의 규칙이 없습니다'}
        </div>
      )
    }
    return (
      <table className="rule-table">
        <thead>
          <tr>
            <th className="rule-col-enabled">사용</th>
            <th>유형</th>
            <th>대상</th>
            <th>내용</th>
            <th>상태</th>
            <th className="rule-col-actions">작업</th>
          </tr>
        </thead>
        <tbody>
          {visibleRules.map((rule) => {
            const busy = busyRuleId === rule.id
            return (
              <tr key={rule.id} className={rule.enabled ? '' : 'rule-row-disabled'}>
                <td className="rule-col-enabled">
                  <input
                    type="checkbox"
                    aria-label={`규칙 ${rule.id} 사용`}
                    checked={rule.enabled}
                    disabled={busy}
                    onChange={() => toggleEnabled(rule)}
                  />
                </td>
                <td>
                  <span className="badge">{RULE_TYPE_SPECS[rule.ruleType]?.label ?? rule.ruleType}</span>
                </td>
                <td className="rule-mono">{ruleTarget(rule)}</td>
                <td>
                  <RuleContent rule={rule} />
                </td>
                <td>{renderStatus(rule)}</td>
                <td className="rule-col-actions">
                  <button className="btn btn-outline btn-xs" disabled={busy} onClick={() => setForm({ mode: 'edit', rule })}>
                    수정
                  </button>
                  <button className="btn btn-danger btn-xs" disabled={busy} onClick={() => setDeleting(rule)}>
                    삭제
                  </button>
                </td>
              </tr>
            )
          })}
        </tbody>
      </table>
    )
  }

  return (
    <div className="business-rules">
      <div className="business-rules-toolbar">
        <div className="business-rules-title">
          <span>업무 규칙</span>
          <span className="rule-muted">
            {rules.length}건{inactiveCount > 0 && ` / 적용되지 않음 ${inactiveCount}건`}
          </span>
        </div>
        <select
          className="input business-rules-filter"
          aria-label="유형 필터"
          value={typeFilter}
          onChange={(e) => setTypeFilter(e.target.value as BusinessRuleType | '')}
        >
          <option value="">전체 유형</option>
          {RULE_TYPES.map((type) => (
            <option key={type} value={type}>
              {RULE_TYPE_SPECS[type].label}
            </option>
          ))}
        </select>
        <button className="btn btn-primary" onClick={() => setForm({ mode: 'create' })} disabled={loading}>
          + 규칙 등록
        </button>
        <button className="btn btn-outline" onClick={() => setImporting(true)} disabled={loading}>
          Markdown 가져오기
        </button>
        <BusinessRuleExportLink projectId={projectId} ruleCount={rules.length} />
      </div>

      <div className="business-rules-body scroll-thin">{renderBody()}</div>

      {form && (
        <BusinessRuleForm
          title={form.mode === 'create' ? '업무 규칙 등록' : '업무 규칙 수정'}
          initial={form.mode === 'create' ? emptyRuleRequest() : toRuleRequest(form.rule)}
          isEdit={form.mode === 'edit'}
          tables={tables}
          onClose={closeForm}
          onSubmit={submitForm}
        />
      )}

      {importing && <BusinessRuleImport projectId={projectId} onClose={closeImport} onImported={onImported} />}

      {deleting && (
        <Modal title="업무 규칙 삭제" onClose={closeDelete}>
          <p className="rule-delete-text">
            {RULE_TYPE_SPECS[deleting.ruleType]?.label ?? deleting.ruleType} 규칙 ({ruleTarget(deleting)}) 을
            삭제합니다. 계속할까요?
          </p>
          <div className="rule-form-actions">
            <button className="btn btn-outline" onClick={closeDelete} disabled={busyRuleId === deleting.id}>
              취소
            </button>
            <button className="btn btn-danger" onClick={confirmDelete} disabled={busyRuleId === deleting.id}>
              삭제
            </button>
          </div>
        </Modal>
      )}
    </div>
  )
}
