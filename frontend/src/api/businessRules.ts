import { apiFetch, apiFetchVoid } from './http'
import { API_BASE } from './config'
import type { BusinessRule, BusinessRulePreview, BusinessRuleRequest } from '../types/api'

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
