import { useRef, useState } from 'react'
import { useSqlGeneration } from '../../hooks/useSqlGeneration'
import { useToast } from '../../hooks/useToast'
import { ApiError } from '../../api/http'
import { previewBusinessRules } from '../../api/businessRules'
import type { BusinessRulePreview } from '../../types/api'
import { RulePreview } from './RulePreview'
import './sql-generator.css'

interface SqlGeneratorProps {
  projectId: number
  hasSchema: boolean
}

export function SqlGenerator({ projectId, hasSchema }: SqlGeneratorProps) {
  const { query, setQuery, output, stage, error, generate, abort, copy } = useSqlGeneration(projectId)

  const { showToast } = useToast()
  // 미리보기는 요청한 질문과 함께 둔다. 질문을 고치면 숨기고, 늦게 온 이전 질문의 응답은 버린다
  const [preview, setPreview] = useState<{ query: string; result: BusinessRulePreview } | null>(null)
  const [previewLoading, setPreviewLoading] = useState(false)
  const latestPreviewQueryRef = useRef<string | null>(null)
  const visiblePreview = preview && preview.query === query.trim() ? preview.result : null

  const isBusy = stage !== 'idle'

  const loadPreview = async () => {
    const trimmed = query.trim()
    if (!trimmed) {
      showToast('질문을 입력해 주세요', 'error')
      return
    }
    latestPreviewQueryRef.current = trimmed
    setPreviewLoading(true)
    try {
      const result = await previewBusinessRules(projectId, trimmed)
      if (latestPreviewQueryRef.current === trimmed) setPreview({ query: trimmed, result })
    } catch (err) {
      if (latestPreviewQueryRef.current === trimmed) {
        showToast(err instanceof ApiError ? err.message : '적용될 규칙을 불러오지 못했습니다', 'error')
      }
    } finally {
      if (latestPreviewQueryRef.current === trimmed) setPreviewLoading(false)
    }
  }

  return (
    <div className="sql-generator">
      <div className="sql-input-area">
        <textarea
          className="sql-input"
          placeholder="자연어로 질문하세요. 예) 최근 30일 동안 주문 금액이 가장 높은 고객 상위 10명을 조회해줘"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          onKeyDown={(e) => {
            if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') generate()
          }}
        />
        <div className="sql-input-actions">
          <button className="btn btn-primary" disabled={isBusy || !hasSchema} onClick={generate}>
            {isBusy ? '생성 중...' : '생성'}
          </button>
          {isBusy && (
            <button className="btn btn-outline" onClick={abort}>
              중단
            </button>
          )}
          <button
            className="btn btn-outline"
            disabled={previewLoading || !hasSchema}
            onClick={loadPreview}
            title="LLM 을 호출하지 않고, 질문에 맞는 업무 규칙만 확인합니다"
          >
            {previewLoading ? '확인 중...' : '적용될 규칙 보기'}
          </button>
        </div>
      </div>

      {visiblePreview && <RulePreview preview={visiblePreview} onClose={() => setPreview(null)} />}

      <div className="sql-output-wrapper">
        <div className="sql-output-header">
          <span>생성된 SQL</span>
          {!isBusy && output.trim() && (
            <button className="btn btn-outline btn-xs" onClick={copy}>
              📋 복사
            </button>
          )}
        </div>

        {stage === 'analyzing' && (
          <div className="sql-stage-indicator" role="status" aria-live="polite">
            <div className="sql-stage-label">단계 1/2 · 테이블 분석 중...</div>
            <div className="sql-stage-bar">
              <div className="sql-stage-bar-fill" style={{ width: '45%' }} />
            </div>
          </div>
        )}

        <div className="sql-output-box scroll-thin">
          {error && <span className="sql-error">오류: {error}</span>}
          {!error && !output && stage === 'idle' && (
            <span className="sql-placeholder">위에 질문을 입력하고 생성 버튼을 누르세요</span>
          )}
          {!error && output && (
            <>
              {output}
              {stage === 'streaming' && <span className="sql-cursor" />}
            </>
          )}
        </div>
      </div>
    </div>
  )
}
