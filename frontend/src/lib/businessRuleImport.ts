import type {
  BusinessRuleImportAction,
  BusinessRuleImportPreview,
  BusinessRuleImportResult,
} from '../types/api'

/** 업무 규칙 Markdown 가져오기 (이슈 #36) 화면 보조 함수. 서버 계약은 ProjectBusinessRuleController 가 기준이다 */

export const IMPORT_FILE_ACCEPT = '.md,.markdown'

/** 서버 app.business-rules.import.max-file-bytes 기본값과 같다. 서버 메시지는 이 값과 별개로 그대로 보여 준다 */
export const IMPORT_MAX_FILE_BYTES = 1024 * 1024

export const IMPORT_ACTION_LABEL: Record<BusinessRuleImportAction, string> = {
  CREATE: '등록',
  SKIP_SAME: '이미 있음',
  CONFLICT: '충돌',
}

/** 파일을 고르자마자 서버에 보내기 전에 크기를 확인한다. 문제가 없으면 null */
export function checkImportFile(file: { size: number }): string | null {
  if (file.size > IMPORT_MAX_FILE_BYTES) {
    return `파일 크기는 1MB(${IMPORT_MAX_FILE_BYTES}바이트)를 넘을 수 없습니다`
  }
  return null
}

/**
 * 미리보기와 확정 요청 본문. 미리보기는 allowPartial 을 보내지 않는다.
 * allowPartial 은 서버가 문자열 "true"/"false" 로 받는다.
 */
export function buildImportFormData(file: File, allowPartial?: boolean): FormData {
  const formData = new FormData()
  formData.append('file', file)
  if (allowPartial !== undefined) {
    formData.append('allowPartial', allowPartial ? 'true' : 'false')
  }
  return formData
}

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

/**
 * 확정 400 본문에서 미리보기를 꺼낸다. 오류/충돌 거절이면 {"error", "preview"} 이고,
 * 상한 초과, 파일 단위 오류, allowPartial 값 오류는 {"error"} 만 있어 null 을 돌려준다.
 */
export function readImportRejection(body: unknown): BusinessRuleImportPreview | null {
  if (!isObject(body) || !isObject(body.preview)) return null
  const preview = body.preview
  if (!Array.isArray(preview.items) || !Array.isArray(preview.errors)) return null
  if (!isObject(preview.summary) || !isObject(preview.limit)) return null
  return preview as unknown as BusinessRuleImportPreview
}

export function hasImportProblems(preview: BusinessRuleImportPreview): boolean {
  return preview.summary.error > 0 || preview.summary.conflict > 0
}

export interface ImportConfirmState {
  disabled: boolean
  /** 오류나 충돌이 있으면 나머지만 등록하도록 true 를 보낸다 */
  allowPartial: boolean
  label: string
  /** 비활성 이유. 활성이면 null */
  reason: string | null
}

export function importConfirmState(preview: BusinessRuleImportPreview): ImportConfirmState {
  const count = preview.summary.create
  const allowPartial = hasImportProblems(preview)
  const label = allowPartial ? `오류/충돌 제외하고 ${count}건 등록` : `${count}건 등록`
  if (preview.limit.exceeded) {
    return {
      disabled: true,
      allowPartial,
      label,
      reason: `등록 후 규칙 수(${preview.limit.afterImport}건)가 프로젝트 상한(${preview.limit.max}건)을 넘어 등록할 수 없습니다`,
    }
  }
  if (count === 0) {
    return { disabled: true, allowPartial, label, reason: '새로 등록할 규칙이 없습니다' }
  }
  return { disabled: false, allowPartial, label, reason: null }
}

export function formatImportSummary(summary: BusinessRuleImportPreview['summary']): string {
  return `등록 ${summary.create}건 / 이미 있음 ${summary.skipSame}건 / 충돌 ${summary.conflict}건 / 오류 ${summary.error}건`
}

export function formatImportResult(result: BusinessRuleImportResult): string {
  return `등록 ${result.created}건 / 이미 있음 ${result.skippedSame}건 / 충돌 ${result.conflict}건 / 오류 ${result.error}건`
}
