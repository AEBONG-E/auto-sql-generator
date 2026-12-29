import { useEffect, useReducer, useRef, type RefObject } from 'react'
import * as rulesApi from '../../api/businessRules'
import { RULE_TYPE_SPECS, formatValueItems, ruleTarget } from '../../lib/businessRule'
import {
  IMPORT_ACTION_LABEL,
  IMPORT_FILE_ACCEPT,
  clearImportFileBeforeDrop,
  formatImportResult,
  formatImportSummary,
  importConfirmState,
  restoreImportFileOnCancel,
  takeImportFile,
} from '../../lib/businessRuleImport'
import {
  INITIAL_IMPORT_STATE,
  confirmImport,
  importReducer,
  selectImportFile,
  type ImportBusy,
} from '../../lib/businessRuleImportState'
import type {
  BusinessRule,
  BusinessRuleImportError,
  BusinessRuleImportItem,
  BusinessRuleImportPreview,
  BusinessRuleImportResult,
} from '../../types/api'
import { Modal } from '../common/Modal'
import { Spinner } from '../common/Spinner'

/*
 * 업무 규칙 Markdown 가져오기 (이슈 #36 설계 5.3).
 * 파일 내용(제목, 조건, 오류 메시지)은 React 텍스트로만 표시한다 (dangerouslySetInnerHTML 금지).
 */

/** ruleTarget, formatValueItems 는 규칙 내용 필드만 읽으므로 미리보기 규칙에도 쓴다 */
function asRule(item: BusinessRuleImportItem): BusinessRule {
  return { ...item.rule, id: item.existingRuleId ?? 0, targetStatus: 'OK', createdAt: '', updatedAt: '' }
}

function ItemContent({ item }: { item: BusinessRuleImportItem }) {
  const rule = item.rule
  const values = formatValueItems(asRule(item))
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
      {!rule.enabled && <div className="rule-muted">사용 안 함</div>}
    </div>
  )
}

function actionText(item: BusinessRuleImportItem): string {
  const label = IMPORT_ACTION_LABEL[item.action] ?? item.action
  return item.existingRuleId != null ? `${label} (규칙 ${item.existingRuleId})` : label
}

export function ImportItemTable({ items }: { items: BusinessRuleImportItem[] }) {
  if (items.length === 0) return null
  return (
    <table className="rule-table rule-import-table" aria-label="처리 목록">
      <thead>
        <tr>
          <th className="rule-import-col-line">행</th>
          <th>유형</th>
          <th>대상</th>
          <th>내용</th>
          <th>처리</th>
        </tr>
      </thead>
      <tbody>
        {items.map((item, index) => (
          <tr key={`${item.line}-${index}`}>
            <td className="rule-import-col-line">{item.line}</td>
            <td>
              <span className="badge">{RULE_TYPE_SPECS[item.rule.ruleType]?.label ?? item.rule.ruleType}</span>
            </td>
            <td className="rule-mono">{ruleTarget(asRule(item))}</td>
            <td>
              <ItemContent item={item} />
            </td>
            <td className={`rule-import-action rule-import-action-${item.action.toLowerCase()}`}>{actionText(item)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

/** 오류는 행 번호 기준이다. heading 은 잘리거나 null 일 수 있고 여러 절에 같을 수 있으며, key 도 null 일 수 있다 */
export function ImportErrorTable({
  errors,
  truncated,
  total,
}: {
  errors: BusinessRuleImportError[]
  truncated: boolean
  total: number
}) {
  if (errors.length === 0) return null
  return (
    <div className="rule-import-errors">
      <table className="rule-table rule-import-table" aria-label="오류 목록">
        <thead>
          <tr>
            <th className="rule-import-col-line">행</th>
            <th>절</th>
            <th>키</th>
            <th>이유</th>
          </tr>
        </thead>
        <tbody>
          {errors.map((error, index) => (
            <tr key={`${error.line}-${index}`}>
              <td className="rule-import-col-line">{error.line}</td>
              <td className="rule-import-heading">{error.heading || '-'}</td>
              <td className="rule-import-key">{error.key ?? '-'}</td>
              <td className="rule-import-message">{error.message}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {truncated && (
        <div className="rule-muted rule-import-note">
          오류가 더 있습니다. 전체 {total}건 중 처음 {errors.length}건만 표시합니다
        </div>
      )}
    </div>
  )
}

function PreviewPanel({ preview }: { preview: BusinessRuleImportPreview }) {
  const { limit } = preview
  return (
    <div className="rule-import-section">
      <div className="rule-import-summary" role="status">
        <strong>{formatImportSummary(preview.summary)}</strong>
        <span className="rule-muted">
          규칙 절 {preview.totalSections}개 / 현재 규칙 {limit.current}건, 등록 후 {limit.afterImport}건 (상한 {limit.max}건)
        </span>
      </div>
      <ImportItemTable items={preview.items} />
      <ImportErrorTable errors={preview.errors} truncated={preview.errorsTruncated} total={preview.summary.error} />
    </div>
  )
}

function ResultPanel({
  result,
  outcomeRef,
}: {
  result: BusinessRuleImportResult
  outcomeRef?: RefObject<HTMLDivElement | null>
}) {
  return (
    <div className="rule-import-section">
      <div className="rule-import-summary rule-import-done" role="status" tabIndex={-1} ref={outcomeRef}>
        <strong>가져오기를 마쳤습니다: {formatImportResult(result)}</strong>
      </div>
      <ImportErrorTable errors={result.errors} truncated={result.errors.length < result.error} total={result.error} />
    </div>
  )
}

export interface BusinessRuleImportBodyProps {
  templateUrl: string
  /** 화면이 쓰는 파일. 안내 줄의 이름과 선택창 취소 뒤 입력의 파일이 모두 이 값을 따른다 */
  file: File | null
  preview: BusinessRuleImportPreview | null
  result: BusinessRuleImportResult | null
  error: string | null
  busy: ImportBusy
  /** 확정이 끝나면 포커스를 받을 영역. 실패면 오류 메시지, 성공이면 결과 요약에 붙는다 */
  outcomeRef?: RefObject<HTMLDivElement | null>
  onFileChange: (selected: File | null) => void
  onConfirm: () => void
  onClose: () => void
}

/** 상태 없이 그리기만 하는 본문. 테스트에서 상태별 화면을 직접 그린다 */
export function BusinessRuleImportBody({
  templateUrl,
  file,
  preview,
  result,
  error,
  busy,
  outcomeRef,
  onFileChange,
  onConfirm,
  onClose,
}: BusinessRuleImportBodyProps) {
  const confirm = preview && !result ? importConfirmState(preview) : null
  return (
    <>
      <div className="rule-import-body scroll-thin">
        <div className="rule-import-file">
          <input
            type="file"
            accept={IMPORT_FILE_ACCEPT}
            aria-label="Markdown 파일 선택"
            ref={(input) => (input ? restoreImportFileOnCancel(input, file) : undefined)}
            // 입력값이 남아 있으면 같은 파일을 다시 골라도 change 가 나지 않으므로 선택창을 열기 직전에 비운다.
            // Enter/Space 로 열 때도 click 이 난다. 취소하면 위 ref 가 원래 파일로 되돌린다
            onClick={(e) => {
              e.currentTarget.value = ''
            }}
            onDrop={(e) => clearImportFileBeforeDrop(e.currentTarget, e.dataTransfer)}
            onChange={(e) => onFileChange(takeImportFile(e.currentTarget))}
            disabled={busy !== null}
          />
          <a className="rule-import-template" href={templateUrl} download>
            양식 예시 내려받기
          </a>
        </div>
        <div className="rule-form-hint">
          Markdown 파일(.md, .markdown), 1MB 이하. 고르면 미리보기를 보여 주고, 등록은 확인 후에 합니다
          {file && <span className="rule-import-filename"> / 선택한 파일: {file.name}</span>}
        </div>

        {busy === 'preview' && (
          <div className="rule-import-loading">
            <Spinner /> 파일을 확인하고 있습니다
          </div>
        )}
        {error && (
          <div className="rule-form-error" role="alert" tabIndex={-1} ref={outcomeRef}>
            {error}
          </div>
        )}
        {result ? <ResultPanel result={result} outcomeRef={outcomeRef} /> : preview && <PreviewPanel preview={preview} />}
        {confirm?.reason && <div className="rule-import-warning">{confirm.reason}</div>}
      </div>

      <div className="rule-form-actions">
        <button className="btn btn-outline" onClick={onClose} disabled={busy === 'confirm'}>
          {result ? '닫기' : '취소'}
        </button>
        {confirm && (
          // 처리 중에 disabled 로 바꾸면 포커스가 모달 밖으로 나간다. 중복 등록은 confirmImport 가 막는다
          <button
            className="btn btn-primary"
            onClick={onConfirm}
            disabled={confirm.disabled}
            aria-disabled={busy !== null}
          >
            {busy === 'confirm' ? '등록 중...' : confirm.label}
          </button>
        )}
      </div>
    </>
  )
}

interface BusinessRuleImportProps {
  projectId: number
  /** 참조를 고정해 넘긴다 (Modal 은 onClose 가 바뀌면 포커스를 처음 입력으로 옮긴다) */
  onClose: () => void
  /** 확정 성공 후 목록을 다시 읽는다. 모달이 닫혀도 호출된다 */
  onImported: (result: BusinessRuleImportResult) => void
}

export function BusinessRuleImport({ projectId, onClose, onImported }: BusinessRuleImportProps) {
  const [state, dispatch] = useReducer(importReducer, INITIAL_IMPORT_STATE)
  const { file, preview, result, error, busy } = state
  const requestSeq = useRef(0)
  const outcomeRef = useRef<HTMLDivElement>(null)
  const wasConfirming = useRef(false)

  // 확정이 끝나면 등록 버튼이 사라지거나 비활성이 될 수 있으므로 결과나 오류 메시지로 포커스를 옮긴다
  useEffect(() => {
    if (wasConfirming.current && busy === null) outcomeRef.current?.focus()
    wasConfirming.current = busy === 'confirm'
  }, [busy])

  const onFileChange = (selected: File | null) => {
    void selectImportFile(projectId, selected, ++requestSeq.current, dispatch)
  }

  const onConfirm = () => void confirmImport(projectId, state, dispatch, onImported)

  return (
    <Modal title="Markdown 가져오기" onClose={onClose} className="rule-import-dialog">
      <BusinessRuleImportBody
        templateUrl={rulesApi.businessRuleTemplateUrl(projectId)}
        file={file}
        preview={preview}
        result={result}
        error={error}
        busy={busy}
        outcomeRef={outcomeRef}
        onFileChange={onFileChange}
        onConfirm={onConfirm}
        onClose={onClose}
      />
    </Modal>
  )
}
