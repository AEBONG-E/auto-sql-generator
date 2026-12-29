import * as rulesApi from '../api/businessRules'
import { ApiError } from '../api/http'
import type { BusinessRuleImportPreview, BusinessRuleImportResult } from '../types/api'
import { checkImportFile, importConfirmState } from './businessRuleImport'

/** 업무 규칙 Markdown 가져오기 (이슈 #36) 화면의 상태 전환. 화면과 테스트가 같은 함수를 쓴다 */

export type ImportBusy = 'preview' | 'confirm' | null

export interface ImportState {
  /** 파일을 고를 때마다 바뀌는 번호. 이 번호와 다른 요청의 응답은 버린다 */
  seq: number
  file: File | null
  preview: BusinessRuleImportPreview | null
  result: BusinessRuleImportResult | null
  error: string | null
  busy: ImportBusy
}

export const INITIAL_IMPORT_STATE: ImportState = {
  seq: 0,
  file: null,
  preview: null,
  result: null,
  error: null,
  busy: null,
}

export type ImportAction =
  | { type: 'fileSelected'; seq: number; file: File | null; error: string | null }
  | { type: 'previewLoaded'; seq: number; preview: BusinessRuleImportPreview }
  | { type: 'confirmStarted'; seq: number }
  | { type: 'confirmed'; seq: number; result: BusinessRuleImportResult }
  /** preview 가 있으면 표를 그 내용으로 바꾸고, null 이면 보던 표를 그대로 둔다 */
  | { type: 'failed'; seq: number; message: string; preview: BusinessRuleImportPreview | null }

export function importReducer(state: ImportState, action: ImportAction): ImportState {
  if (action.type === 'fileSelected') {
    const { seq, file, error } = action
    return { ...INITIAL_IMPORT_STATE, seq, file, error, busy: file ? 'preview' : null }
  }
  if (action.seq !== state.seq) return state
  switch (action.type) {
    case 'previewLoaded':
      return { ...state, preview: action.preview, busy: null }
    case 'confirmStarted':
      return { ...state, error: null, busy: 'confirm' }
    case 'confirmed':
      return { ...state, result: action.result, busy: null }
    case 'failed':
      return { ...state, preview: action.preview ?? state.preview, error: action.message, busy: null }
  }
}

type Dispatch = (action: ImportAction) => void

function errorMessage(err: unknown, fallback: string): string {
  return err instanceof ApiError ? err.message : fallback
}

/** 파일을 고르면 크기를 확인하고 미리보기를 요청한다. seq 는 고를 때마다 새 번호를 넘긴다 */
export async function selectImportFile(
  projectId: number,
  selected: File | null,
  seq: number,
  dispatch: Dispatch,
): Promise<void> {
  const error = selected ? checkImportFile(selected) : null
  const file = error ? null : selected
  dispatch({ type: 'fileSelected', seq, file, error })
  if (!file) return
  try {
    const preview = await rulesApi.previewBusinessRuleImport(projectId, file)
    dispatch({ type: 'previewLoaded', seq, preview })
  } catch (err) {
    dispatch({ type: 'failed', seq, message: errorMessage(err, '미리보기를 만들지 못했습니다'), preview: null })
  }
}

/** 확정한다. 처리 중이면 아무것도 하지 않는다 (등록 버튼은 처리 중에도 포커스를 지키려고 눌리는 상태로 둔다) */
export async function confirmImport(
  projectId: number,
  state: ImportState,
  dispatch: Dispatch,
  onImported: (result: BusinessRuleImportResult) => void,
): Promise<void> {
  const { seq, file, preview, busy } = state
  if (busy !== null || !file || !preview) return
  const confirm = importConfirmState(preview)
  if (confirm.disabled) return
  dispatch({ type: 'confirmStarted', seq })
  try {
    const result = await rulesApi.importBusinessRules(projectId, file, confirm.allowPartial)
    onImported(result)
    dispatch({ type: 'confirmed', seq, result })
  } catch (err) {
    // 오류/충돌 거절이면 확정 시점의 미리보기로 표를 바꾼다. 그 외 400 은 메시지만 보여 준다
    const rejected = err instanceof rulesApi.BusinessRuleImportRejectedError ? err.preview : null
    dispatch({ type: 'failed', seq, message: errorMessage(err, '업무 규칙을 가져오지 못했습니다'), preview: rejected })
  }
}
