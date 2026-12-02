// 업무 규칙 Markdown 가져오기 화면 테스트 (이슈 #36).
// 테스트 도구 의존성(vitest, jsdom)이 없어 Node 내장 node:test 와 이미 있는 vite(ssrLoadModule, 포트를 열지 않음),
// react-dom/server 로 TS/TSX 모듈을 불러 정적 렌더링과 API 함수를 확인한다. 데이터는 모두 가상 값이다.
import { test, before, after, afterEach } from 'node:test'
import assert from 'node:assert/strict'
import { fileURLToPath } from 'node:url'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { createServer } from 'vite'

const root = fileURLToPath(new URL('..', import.meta.url))
let server
const load = (path) => server.ssrLoadModule(`/${path}`)

let lib
let api
let view
const realFetch = globalThis.fetch

before(async () => {
  server = await createServer({
    root,
    configFile: false,
    logLevel: 'error',
    appType: 'custom',
    server: { middlewareMode: true, hmr: false, ws: false },
    optimizeDeps: { noDiscovery: true, include: [] },
  })
  lib = await load('src/lib/businessRuleImport.ts')
  api = await load('src/api/businessRules.ts')
  view = await load('src/components/BusinessRules/BusinessRuleImport.tsx')
})

afterEach(() => {
  globalThis.fetch = realFetch
})

after(async () => {
  globalThis.fetch = realFetch
  await server?.close()
})

function rule(overrides = {}) {
  return {
    ruleType: 'TERM',
    term: null,
    termAliases: null,
    tableName: 'shop_order',
    columnName: null,
    relatedTableName: null,
    conditionText: null,
    valueItems: [],
    autoInclude: false,
    description: null,
    enabled: true,
    ...overrides,
  }
}

function preview(overrides = {}) {
  return {
    totalSections: 4,
    items: [
      { line: 3, heading: '용어: 취소 주문', action: 'CREATE', existingRuleId: null,
        rule: rule({ term: '취소 주문', conditionText: "order_status IN ('C1', 'C2')" }) },
      { line: 8, heading: '기간 기준: shop_order', action: 'SKIP_SAME', existingRuleId: 12,
        rule: rule({ ruleType: 'PERIOD_COLUMN', columnName: 'ordered_at' }) },
      { line: 11, heading: '함께 쓰는 테이블: shop_order -> shop_payment', action: 'CONFLICT', existingRuleId: 15,
        rule: rule({ ruleType: 'JOIN_WITH', relatedTableName: 'shop_payment', autoInclude: true }) },
    ],
    errors: [
      { line: 15, heading: '용어: 휴면 회원', key: null, message: '닫히지 않은 코드 펜스가 있습니다' },
      { line: 15, heading: '용어: 휴면 회원', key: '컬럼', message: '컬럼을 찾을 수 없습니다: shop_member.member_stat' },
      { line: 1, heading: null, key: null, message: '첫 절 이전 항목행입니다' },
    ],
    errorsTruncated: false,
    summary: { create: 1, skipSame: 1, conflict: 1, error: 3 },
    limit: { current: 10, max: 500, afterImport: 11, exceeded: false },
    ...overrides,
  }
}

function renderBody(props) {
  return renderToStaticMarkup(
    createElement(view.BusinessRuleImportBody, {
      templateUrl: '/api/v1/projects/1/business-rules/import/template',
      fileName: 'rules.md',
      preview: null,
      result: null,
      error: null,
      busy: null,
      onFileChange: () => {},
      onConfirm: () => {},
      onClose: () => {},
      ...props,
    }),
  )
}

function confirmButton(html) {
  const buttons = [...html.matchAll(/<button[^>]*>([^<]*)<\/button>/g)]
  return buttons.find((m) => m[0].includes('btn-primary'))
}

test('미리보기: 요약 줄, 처리 표(유형 이름, 처리와 기존 규칙 ID)를 보여 준다', () => {
  const html = renderBody({ preview: preview() })
  assert.match(html, /등록 1건 \/ 이미 있음 1건 \/ 충돌 1건 \/ 오류 3건/)
  assert.match(html, /규칙 절 4개/)
  assert.match(html, /aria-label="처리 목록"/)
  assert.match(html, /기간 기준 컬럼/)
  assert.match(html, /shop_order \+ shop_payment/)
  assert.match(html, /이미 있음 \(규칙 12\)/)
  assert.match(html, /충돌 \(규칙 15\)/)
  assert.match(html, /order_status IN \(&#x27;C1&#x27;, &#x27;C2&#x27;\)/)
})

test('오류 표: 같은 행 오류 2건, heading/key 가 null 이면 - 로 보이고, 잘림 안내를 보여 준다', () => {
  const html = renderBody({ preview: preview({ errorsTruncated: true, summary: { create: 1, skipSame: 1, conflict: 1, error: 250 } }) })
  assert.match(html, /aria-label="오류 목록"/)
  const errorTable = html.slice(html.indexOf('aria-label="오류 목록"'))
  const rows = [...errorTable.matchAll(/<tr><td class="rule-import-col-line">(\d+)<\/td><td class="rule-import-heading">([^<]*)<\/td><td class="rule-import-key">([^<]*)<\/td>/g)]
  assert.deepEqual(
    rows.map((m) => [m[1], m[2], m[3]]),
    [['15', '용어: 휴면 회원', '-'], ['15', '용어: 휴면 회원', '컬럼'], ['1', '-', '-']],
  )
  assert.match(html, /오류가 더 있습니다. 전체 250건 중 처음 3건만 표시합니다/)
})

test('파일 내용은 텍스트로만 표시한다 (HTML 이 해석되지 않는다)', () => {
  const p = preview({ errors: [{ line: 4, heading: '용어: <img src=x onerror=alert(1)>', key: null, message: '<b>x</b>' }] })
  const html = renderBody({ preview: p })
  assert.ok(!html.includes('<img src=x'))
  assert.match(html, /&lt;img src=x onerror=alert\(1\)&gt;/)
  assert.match(html, /&lt;b&gt;x&lt;\/b&gt;/)
})

test('확정 버튼: 오류/충돌이 있으면 나머지만 등록 문구, 없으면 n건 등록', () => {
  const withProblems = confirmButton(renderBody({ preview: preview() }))
  assert.equal(withProblems[1], '오류/충돌 제외하고 1건 등록')
  assert.ok(!/disabled/.test(withProblems[0]))

  const clean = preview({ errors: [], summary: { create: 2, skipSame: 0, conflict: 0, error: 0 } })
  const button = confirmButton(renderBody({ preview: clean }))
  assert.equal(button[1], '2건 등록')
  assert.equal(lib.importConfirmState(clean).allowPartial, false)
  assert.equal(lib.importConfirmState(preview()).allowPartial, true)
})

test('확정 버튼: 상한 초과면 비활성이고 경고를 보여 준다', () => {
  const p = preview({ limit: { current: 499, max: 500, afterImport: 501, exceeded: true } })
  const html = renderBody({ preview: p })
  assert.match(confirmButton(html)[0], /disabled/)
  assert.match(html, /등록 후 규칙 수\(501건\)가 프로젝트 상한\(500건\)을 넘어 등록할 수 없습니다/)
})

test('확정 버튼: 등록 대상이 0건이면 비활성이다', () => {
  const p = preview({ summary: { create: 0, skipSame: 1, conflict: 0, error: 0 }, errors: [] })
  assert.match(confirmButton(renderBody({ preview: p }))[0], /disabled/)
})

test('오류 메시지(400 등)는 모달 안에 그대로 보여 준다', () => {
  const html = renderBody({ error: '파일 크기는 10MB를 초과할 수 없습니다' })
  assert.match(html, /role="alert">파일 크기는 10MB를 초과할 수 없습니다</)
})

test('결과: 확정 응답의 실제 건수와 오류를 보여 주고 확정 버튼은 없다', () => {
  const result = { created: 1, skippedSame: 1, conflict: 1, error: 1, createdRuleIds: [31],
    errors: [{ line: 15, heading: null, key: null, message: '닫히지 않은 주석이 있습니다' }] }
  const html = renderBody({ preview: preview(), result })
  assert.match(html, /가져오기를 마쳤습니다: 등록 1건 \/ 이미 있음 1건 \/ 충돌 1건 \/ 오류 1건/)
  assert.match(html, /닫히지 않은 주석이 있습니다/)
  assert.equal(confirmButton(html), undefined)
  assert.match(html, />닫기</)
})

test('파일 크기: 1MB 를 넘으면 서버에 보내기 전에 막는다', () => {
  assert.equal(lib.checkImportFile({ size: 1024 * 1024 }), null)
  assert.match(lib.checkImportFile({ size: 1024 * 1024 + 1 }), /1MB/)
})

function mockFetch(status, body) {
  const calls = []
  globalThis.fetch = async (url, init) => {
    calls.push({ url, init })
    return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
  }
  return calls
}

const file = () => new File(['## 용어: 취소 주문\n- 테이블: shop_order\n'], 'rules.md', { type: 'text/markdown' })

test('미리보기 요청: file 만 multipart 로 보내고 allowPartial 은 보내지 않는다', async () => {
  const calls = mockFetch(200, preview())
  const f = file()
  await api.previewBusinessRuleImport(7, f)
  assert.equal(calls[0].url, '/api/v1/projects/7/business-rules/import/preview')
  assert.equal(calls[0].init.method, 'POST')
  assert.equal(calls[0].init.headers, undefined)
  assert.equal(calls[0].init.body.get('file').name, 'rules.md')
  assert.equal(calls[0].init.body.has('allowPartial'), false)
})

test('확정 요청: allowPartial 을 문자열 "true"/"false" 로 보내고 같은 File 을 다시 보낸다', async () => {
  const f = file()
  for (const [flag, expected] of [[true, 'true'], [false, 'false']]) {
    const calls = mockFetch(201, { created: 1, skippedSame: 0, conflict: 0, error: 0, createdRuleIds: [31], errors: [] })
    const res = await api.importBusinessRules(7, f, flag)
    assert.equal(calls[0].url, '/api/v1/projects/7/business-rules/import')
    assert.equal(calls[0].init.body.get('allowPartial'), expected)
    assert.equal(calls[0].init.body.get('file').name, 'rules.md')
    assert.deepEqual(res.createdRuleIds, [31])
  }
})

test('확정 400 + preview: 거절 오류에 메시지와 확정 시점 미리보기를 담는다', async () => {
  const p = preview()
  mockFetch(400, { error: '오류 3건, 충돌 1건이 있어 등록하지 않았습니다', preview: p })
  await assert.rejects(api.importBusinessRules(7, file(), false), (err) => {
    assert.ok(err instanceof api.BusinessRuleImportRejectedError)
    assert.equal(err.status, 400)
    assert.equal(err.message, '오류 3건, 충돌 1건이 있어 등록하지 않았습니다')
    assert.deepEqual(err.preview.summary, p.summary)
    return true
  })
})

test('확정 400 preview 없음(상한 초과, 파일 단위 오류): 메시지만 담은 ApiError', async () => {
  for (const message of [
    '업무 규칙은 프로젝트당 500개까지 등록할 수 있습니다 (현재 499개, 등록 대상 2개)',
    '파일 크기는 1048576바이트를 넘을 수 없습니다',
    '파일 크기는 10MB를 초과할 수 없습니다',
    'allowPartial은 true 또는 false 여야 합니다',
  ]) {
    mockFetch(400, { error: message })
    await assert.rejects(api.importBusinessRules(7, file(), true), (err) => {
      assert.ok(!(err instanceof api.BusinessRuleImportRejectedError))
      assert.equal(err.name, 'ApiError')
      assert.equal(err.message, message)
      return true
    })
  }
})

test('양식 예시 주소', () => {
  assert.equal(api.businessRuleTemplateUrl(7), '/api/v1/projects/7/business-rules/import/template')
})
