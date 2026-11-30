import { RULE_TYPE_SPECS, ruleTarget } from '../../lib/businessRule'
import type { BusinessRulePreview } from '../../types/api'

interface RulePreviewProps {
  preview: BusinessRulePreview
  onClose: () => void
}

/**
 * 업무 규칙 미리보기 (LLM 호출 없음). 질문에 매칭된 용어와 그 규칙이 끌어오는 테이블 기준이며,
 * 생성 1단계(LLM 테이블 선별)에서 고를 테이블은 알 수 없으므로 실제 생성 때는 규칙이 더 붙을 수 있다.
 */
export function RulePreview({ preview, onClose }: RulePreviewProps) {
  const { matchedTerms, selectedTables, autoIncludedTables, rules, skippedRuleCount } = preview
  return (
    <div className="rule-preview" role="region" aria-label="적용될 규칙">
      <div className="rule-preview-header">
        <span>적용될 규칙 (용어 매칭 기준)</span>
        <button className="btn btn-ghost btn-xs" onClick={onClose}>
          닫기
        </button>
      </div>
      <div className="rule-preview-body">
        <div>
          <span className="rule-preview-key">매칭된 용어</span>
          {matchedTerms.length === 0
            ? '없음'
            : matchedTerms.map((m) => `${m.term} ("${m.matchedText}", ${m.tableName})`).join(', ')}
        </div>
        <div>
          <span className="rule-preview-key">포함될 테이블</span>
          {selectedTables.length === 0 ? '없음' : selectedTables.join(', ')}
          {autoIncludedTables.length > 0 && ` (자동 포함: ${autoIncludedTables.join(', ')})`}
        </div>
        <div>
          <span className="rule-preview-key">규칙 {rules.length}건</span>
          {rules.length === 0 && '없음'}
        </div>
        {rules.length > 0 && (
          <ul className="rule-preview-list">
            {rules.map((rule) => (
              <li key={rule.id}>
                [{RULE_TYPE_SPECS[rule.ruleType]?.label ?? rule.ruleType}] {ruleTarget(rule)}
                {rule.term && ` - ${rule.term}`}
                {rule.conditionText && ` : ${rule.conditionText}`}
              </li>
            ))}
          </ul>
        )}
        {skippedRuleCount > 0 && (
          <div className="rule-preview-warn">
            사용 중이지만 대상이 정의서에 없어 빠지는 규칙 {skippedRuleCount}건이 있습니다 (업무 규칙 탭에서 확인)
          </div>
        )}
        <div className="rule-preview-note">
          생성 1단계에서 질문에 맞는 테이블이 더 선택되면 그 테이블의 규칙도 함께 적용됩니다
        </div>
      </div>
    </div>
  )
}
