import { ApiError, apiFetch, apiFetchVoid, parseErrorMessage } from './http'
import { API_BASE } from './config'
import { buildImportFormData, readImportRejection } from '../lib/businessRuleImport'
import type {
  BusinessRule,
  BusinessRuleImportPreview,
  BusinessRuleImportResult,
  BusinessRulePreview,
  BusinessRuleRequest,
} from '../types/api'

const base = (projectId: number) => `${API_BASE}/api/v1/projects/${projectId}/business-rules`

const JSON_HEADERS = { 'Content-Type': 'application/json' }

export function listBusinessRules(projectId: number): Promise<BusinessRule[]> {
  return apiFetch<BusinessRule[]>(base(projectId))
}

export function createBusinessRule(projectId: number, body: BusinessRuleRequest): Promise<BusinessRule> {
  return apiFetch<BusinessRule>(base(projectId), {
    method: 'POST',
    headers: JSON_HEADERS,
    body: JSON.stringify(body),
  })
}

export function updateBusinessRule(
  projectId: number,
  ruleId: number,
  body: BusinessRuleRequest,
): Promise<BusinessRule> {
  return apiFetch<BusinessRule>(`${base(projectId)}/${ruleId}`, {
    method: 'PUT',
    headers: JSON_HEADERS,
    body: JSON.stringify(body),
  })
}

export function deleteBusinessRule(projectId: number, ruleId: number): Promise<void> {
  return apiFetchVoid(`${base(projectId)}/${ruleId}`, { method: 'DELETE' })
}

export function previewBusinessRules(projectId: number, query: string): Promise<BusinessRulePreview> {
  return apiFetch<BusinessRulePreview>(`${base(projectId)}/preview`, {
    method: 'POST',
    headers: JSON_HEADERS,
    body: JSON.stringify({ query }),
  })
}

/** Markdown 가져오기 미리보기 (이슈 #36). Content-Type 은 브라우저가 multipart 경계와 함께 정한다 */
export function previewBusinessRuleImport(projectId: number, file: File): Promise<BusinessRuleImportPreview> {
  return apiFetch<BusinessRuleImportPreview>(`${base(projectId)}/import/preview`, {
    method: 'POST',
    body: buildImportFormData(file),
  })
}

/** 오류/충돌이 있어 확정이 거절된 400. 서버가 확정 시점에 다시 해석한 미리보기를 담는다 */
export class BusinessRuleImportRejectedError extends ApiError {
  preview: BusinessRuleImportPreview

  constructor(message: string, status: number, preview: BusinessRuleImportPreview) {
    super(message, status)
    this.name = 'BusinessRuleImportRejectedError'
    this.preview = preview
  }
}

/**
 * Markdown 가져오기 확정 (이슈 #36). 미리보기에 쓴 File 을 다시 보낸다 (서버가 다시 해석한다).
 * 400 본문에 preview 가 있으면 BusinessRuleImportRejectedError, 없으면 ApiError 를 던진다.
 */
export async function importBusinessRules(
  projectId: number,
  file: File,
  allowPartial: boolean,
): Promise<BusinessRuleImportResult> {
  const res = await fetch(`${base(projectId)}/import`, {
    method: 'POST',
    body: buildImportFormData(file, allowPartial),
  })
  if (!res.ok) {
    const message = await parseErrorMessage(res)
    let body: unknown = null
    try {
      body = await res.json()
    } catch {
      body = null
    }
    const preview = res.status === 400 ? readImportRejection(body) : null
    if (preview) {
      throw new BusinessRuleImportRejectedError(message, res.status, preview)
    }
    throw new ApiError(message, res.status)
  }
  return (await res.json()) as BusinessRuleImportResult
}

/** 양식 예시 파일 주소. <a href download> 로 내려받는다 */
export function businessRuleTemplateUrl(projectId: number): string {
  return `${base(projectId)}/import/template`
}

/** 등록된 규칙 전체를 담은 Markdown 파일 주소 (이슈 #36). <a href download> 로 내려받는다 */
export function businessRuleExportUrl(projectId: number): string {
  return `${base(projectId)}/export`
}
