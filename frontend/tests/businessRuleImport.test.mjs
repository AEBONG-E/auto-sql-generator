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
let flow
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
  flow = await load('src/lib/businessRuleImportState.ts')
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

function bodyProps(props) {
  return {
    templateUrl: '/api/v1/projects/1/business-rules/import/template',
    file: file(),
    preview: null,
    result: null,
    error: null,
    busy: null,
    onFileChange: () => {},
    onConfirm: () => {},
    onClose: () => {},
    ...props,
  }
}

function renderBody(props) {
  return renderToStaticMarkup(createElement(view.BusinessRuleImportBody, bodyProps(props)))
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
  assert.doesNotMatch(withProblems[0], / disabled=/)

  const clean = preview({ errors: [], summary: { create: 2, skipSame: 0, conflict: 0, error: 0 } })
  const button = confirmButton(renderBody({ preview: clean }))
  assert.equal(button[1], '2건 등록')
  assert.equal(lib.importConfirmState(clean).allowPartial, false)
  assert.equal(lib.importConfirmState(preview()).allowPartial, true)
})

test('확정 버튼: 상한 초과면 비활성이고 경고를 보여 준다', () => {
  const p = preview({ limit: { current: 499, max: 500, afterImport: 501, exceeded: true } })
  const html = renderBody({ preview: p })
  assert.match(confirmButton(html)[0], / disabled=/)
  assert.match(html, /등록 후 규칙 수\(501건\)가 프로젝트 상한\(500건\)을 넘어 등록할 수 없습니다/)
})

test('확정 버튼: 등록 대상이 0건이면 비활성이다', () => {
  const p = preview({ summary: { create: 0, skipSame: 1, conflict: 0, error: 0 }, errors: [] })
  assert.match(confirmButton(renderBody({ preview: p }))[0], / disabled=/)
})

test('오류 메시지(400 등)는 모달 안에 그대로 보여 준다', () => {
  const html = renderBody({ error: '파일 크기는 10MB를 초과할 수 없습니다' })
  assert.match(html, /role="alert"[^>]*>파일 크기는 10MB를 초과할 수 없습니다</)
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

/** 화면의 useReducer 자리. 화면과 같은 reducer 와 요청 함수를 쓴다 */
function importStore() {
  const store = {
    state: flow.INITIAL_IMPORT_STATE,
    dispatch: (action) => {
      store.state = flow.importReducer(store.state, action)
    },
    html: () => {
      const { file: selected, preview: shown, result, error, busy } = store.state
      return renderBody({ file: selected, preview: shown, result, error, busy })
    },
  }
  return store
}

/** 요청마다 응답 시점을 테스트가 정한다 */
function deferredFetch() {
  const pending = []
  globalThis.fetch = () =>
    new Promise((resolve) => {
      pending.push((status, body) => resolve(new Response(JSON.stringify(body), { status })))
    })
  return pending
}

function previewOf(term) {
  return preview({
    items: [{ line: 3, heading: `용어: ${term}`, action: 'CREATE', existingRuleId: null, rule: rule({ term }) }],
    errors: [],
    summary: { create: 1, skipSame: 0, conflict: 0, error: 0 },
  })
}

const importResult = { created: 1, skippedSame: 0, conflict: 0, error: 0, createdRuleIds: [31], errors: [] }

async function storeWithPreview(term) {
  const store = importStore()
  mockFetch(200, previewOf(term))
  await flow.selectImportFile(7, file(), 1, store.dispatch)
  assert.equal(store.state.busy, null)
  assert.match(store.html(), new RegExp(term))
  return store
}

test('상태 전환: 확정 400 에 preview 가 있으면 미리보기 표를 그 내용으로 바꾼다', async () => {
  const store = await storeWithPreview('이전 용어')
  mockFetch(400, { error: '충돌 1건이 있어 등록하지 않았습니다', preview: preview() })
  await flow.confirmImport(7, store.state, store.dispatch, () => assert.fail('등록되지 않아야 합니다'))

  const html = store.html()
  assert.doesNotMatch(html, /이전 용어/)
  assert.match(html, /취소 주문/)
  assert.match(html, /충돌 \(규칙 15\)/)
  assert.match(html, /role="alert"[^>]*>충돌 1건이 있어 등록하지 않았습니다</)
  assert.equal(confirmButton(html)[1], '오류/충돌 제외하고 1건 등록')
  assert.equal(store.state.busy, null)
})

test('상태 전환: 확정 실패에 preview 가 없으면 표는 두고 메시지만 보여 준다', async () => {
  for (const [status, body, message] of [
    [400, { error: '상한을 넘었습니다' }, '상한을 넘었습니다'],
    [500, { error: '서버 오류' }, '서버 오류'],
  ]) {
    const store = await storeWithPreview('이전 용어')
    mockFetch(status, body)
    await flow.confirmImport(7, store.state, store.dispatch, () => assert.fail('등록되지 않아야 합니다'))
    assert.match(store.html(), /이전 용어/)
    assert.equal(store.state.error, message)
    assert.equal(store.state.busy, null)
  }
})

test('상태 전환: 늦게 도착한 이전 미리보기 응답(성공, 실패)은 무시한다', async () => {
  for (const [status, body] of [[200, previewOf('이전 용어')], [400, { error: '이전 오류' }]]) {
    const store = importStore()
    const pending = deferredFetch()
    const first = flow.selectImportFile(7, file(), 1, store.dispatch)
    const second = flow.selectImportFile(7, file(), 2, store.dispatch)

    // 새 요청을 기다리는 중에 이전 응답이 와도 처리 중 상태가 풀리지 않는다
    pending[0](status, body)
    await first
    assert.equal(store.state.busy, 'preview')
    assert.equal(store.state.preview, null)
    assert.equal(store.state.error, null)

    pending[1](200, previewOf('새 용어'))
    await second
    assert.match(store.html(), /새 용어/)
    assert.equal(store.state.busy, null)
  }
})

test('상태 전환: 새 응답이 먼저 온 뒤 도착한 이전 응답도 무시한다', async () => {
  const store = importStore()
  const pending = deferredFetch()
  const first = flow.selectImportFile(7, file(), 1, store.dispatch)
  const second = flow.selectImportFile(7, file(), 2, store.dispatch)
  pending[1](200, previewOf('새 용어'))
  await second
  pending[0](200, previewOf('이전 용어'))
  await first
  assert.match(store.html(), /새 용어/)
  assert.doesNotMatch(store.html(), /이전 용어/)
})

test('상태 전환: 파일을 다시 고른 뒤 도착한 이전 확정 응답은 화면에 반영하지 않는다', async () => {
  for (const [status, body, imported] of [
    [201, importResult, 1],
    [400, { error: '이전 거절', preview: preview() }, 0],
  ]) {
    const store = await storeWithPreview('이전 용어')
    const pending = deferredFetch()
    let importedCount = 0
    const confirming = flow.confirmImport(7, store.state, store.dispatch, () => importedCount++)
    const selecting = flow.selectImportFile(7, file(), 2, store.dispatch)
    pending[1](200, previewOf('새 용어'))
    await selecting
    const current = store.state
    pending[0](status, body)
    await confirming
    assert.equal(store.state, current)
    // 서버에는 등록됐으므로 목록은 다시 읽는다
    assert.equal(importedCount, imported)
  }
})

test('확정 처리 중: 다시 눌러도 요청은 한 번이고, 등록 버튼은 포커스를 잃지 않게 disabled 가 아니다', async () => {
  const store = await storeWithPreview('취소 주문')
  const pending = deferredFetch()
  const first = flow.confirmImport(7, store.state, store.dispatch, () => {})
  void flow.confirmImport(7, store.state, store.dispatch, () => {})
  assert.equal(pending.length, 1)

  const [tag, label] = confirmButton(store.html())
  assert.equal(label, '등록 중...')
  assert.match(tag, /aria-disabled="true"/)
  assert.doesNotMatch(tag, / disabled=/)

  pending[0](201, importResult)
  await first
  assert.match(store.html(), /가져오기를 마쳤습니다/)
})

test('확정 결과: 성공 요약과 오류 메시지는 포커스를 받을 수 있다', () => {
  assert.match(renderBody({ preview: preview(), result: importResult }), /rule-import-done" role="status" tabindex="-1"/)
  assert.match(renderBody({ preview: preview(), error: '거절' }), /role="alert" tabindex="-1">거절</)
})

test('파일 이름: 고른 파일이 있을 때만 안내 줄에 보여 준다', () => {
  assert.match(renderBody({ file: file() }), /선택한 파일: rules\.md</)
  assert.doesNotMatch(renderBody({ file: null }), /선택한 파일/)
})

test('상태 전환: 파일을 다시 고르면 이전 미리보기, 결과, 오류를 지우고 새로 확인한다', async () => {
  for (const [status, body, filled] of [
    [201, importResult, 'result'],
    [400, { error: '이전 거절', preview: preview() }, 'error'],
  ]) {
    const store = await storeWithPreview('이전 용어')
    mockFetch(status, body)
    await flow.confirmImport(7, store.state, store.dispatch, () => {})
    assert.ok(store.state.preview)
    assert.ok(store.state[filled])

    const pending = deferredFetch()
    const selected = file()
    const selecting = flow.selectImportFile(7, selected, 2, store.dispatch)
    assert.deepEqual(store.state, { seq: 2, file: selected, preview: null, result: null, error: null, busy: 'preview' })
    pending[0](200, previewOf('새 용어'))
    await selecting
    assert.match(store.html(), /새 용어/)
  }
})

test('상태 전환: 등록에 성공하면 결과를 남기고 처리 중을 푼다', async () => {
  const store = await storeWithPreview('취소 주문')
  mockFetch(201, importResult)
  await flow.confirmImport(7, store.state, store.dispatch, () => {})
  assert.deepEqual(store.state.result, importResult)
  assert.equal(store.state.busy, null)
  // 처리 중이 풀려야 닫기 버튼과 파일 입력을 쓸 수 있다
  assert.doesNotMatch(store.html(), / disabled=/)
})

test('확정 흐름: 오류/충돌이 있으면 allowPartial=true, 없으면 false 로 요청한다', async () => {
  for (const [shown, expected] of [[preview(), 'true'], [previewOf('취소 주문'), 'false']]) {
    const store = importStore()
    mockFetch(200, shown)
    await flow.selectImportFile(7, file(), 1, store.dispatch)
    const calls = mockFetch(201, importResult)
    await flow.confirmImport(7, store.state, store.dispatch, () => {})
    assert.equal(calls.length, 1)
    assert.equal(calls[0].init.body.get('allowPartial'), expected)
  }
})

/** 브라우저 파일 입력 흉내. value 를 비우면 files 가 비고, 스크립트로 바꿀 때는 change 가 나지 않는다 */
class FakeFileInput extends EventTarget {
  files = []
  disabled = false
  cancelListeners = 0
  get value() {
    return this.files[0] ? `C:\\fakepath\\${this.files[0].name}` : ''
  }
  set value(next) {
    assert.equal(next, '')
    this.files = []
  }
  addEventListener(type, listener) {
    if (type === 'cancel') this.cancelListeners++
    super.addEventListener(type, listener)
  }
  removeEventListener(type, listener) {
    if (type === 'cancel') this.cancelListeners--
    super.removeEventListener(type, listener)
  }
}

class FakeDataTransfer {
  files = []
  items = { add: (added) => this.files.push(added) }
}

function findElement(node, type) {
  if (Array.isArray(node)) {
    for (const child of node) {
      const found = findElement(child, type)
      if (found) return found
    }
    return null
  }
  if (!node?.props) return null
  return node.type === type ? node : findElement(node.props.children, type)
}

/**
 * 본문 컴포넌트가 실제로 돌려준 input 의 props(ref, onClick, onChange)로 선택창 동작을 흉내 낸다.
 * React 처럼 상태가 바뀌면 이전 ref 를 해제하고 새 ref 를 연결한다.
 */
function importScreen(t) {
  const realDataTransfer = globalThis.DataTransfer
  globalThis.DataTransfer = FakeDataTransfer
  t.after(() => {
    globalThis.DataTransfer = realDataTransfer
  })
  const store = importStore()
  const input = new FakeFileInput()
  let seq = 0
  let props
  let detach
  let selecting = Promise.resolve()
  const render = () => {
    detach?.()
    const { file: selected, preview: shown, result, error, busy } = store.state
    const onFileChange = (picked) => {
      selecting = flow.selectImportFile(7, picked, ++seq, dispatch)
    }
    const body = view.BusinessRuleImportBody(bodyProps({ file: selected, preview: shown, result, error, busy, onFileChange }))
    props = findElement(body, 'input').props
    detach = props.ref(input)
    input.disabled = props.disabled
  }
  const dispatch = (action) => {
    store.dispatch(action)
    render()
  }
  render()
  const click = () => {
    assert.equal(props.disabled, false)
    props.onClick({ currentTarget: input, target: input })
  }
  return {
    store,
    input,
    dispatch,
    isDisabled: () => props.disabled,
    async pick(picked) {
      click()
      // 브라우저는 이미 들어 있는 파일과 같은 파일을 고르면 change 를 내지 않는다
      if (input.files[0]?.name === picked.name) return
      input.files = [picked]
      props.onChange({ currentTarget: input, target: input })
      await selecting
    },
    /** 끌어다 놓기는 click 없이 drop 만 난다. ignored 는 브라우저가 놓은 파일을 입력에 넣지 않는 경우다 */
    async drop(files, { ignored = false } = {}) {
      props.onDrop({ currentTarget: input, target: input, dataTransfer: { files } })
      if (files.length > 0 && !ignored && !input.disabled) {
        if (input.files[0]?.name === files[0].name) {
          input.dispatchEvent(new Event('cancel', { bubbles: true }))
        } else {
          input.files = [files[0]]
          props.onChange({ currentTarget: input, target: input })
          await selecting
        }
      }
      await new Promise((resolve) => setTimeout(resolve, 5))
    },
    cancel() {
      click()
      assert.equal(input.files.length, 0)
      input.dispatchEvent(new Event('cancel', { bubbles: true }))
    },
  }
}

test('파일 입력: 같은 파일을 다시 골라도 미리보기를 다시 요청하고 입력에 파일이 남는다', async (t) => {
  const screen = importScreen(t)
  mockFetch(400, { error: '파일 오류' })
  await screen.pick(file())
  assert.equal(screen.store.state.error, '파일 오류')

  const calls = mockFetch(200, previewOf('고친 용어'))
  const fixed = file()
  await screen.pick(fixed)
  assert.equal(calls.length, 1)
  assert.equal(screen.input.files[0], fixed)
  assert.match(screen.store.html(), /고친 용어/)
  assert.match(screen.store.html(), /선택한 파일: rules\.md</)
})

test('파일 입력: 선택창을 취소하면(연속 두 번 포함) 화면과 입력이 그대로이고 다시 요청하지 않는다', async (t) => {
  const confirmWith = (status, body) => async (screen) => {
    mockFetch(status, body)
    await flow.confirmImport(7, screen.store.state, screen.dispatch, () => {})
  }
  for (const [filled, prepare] of [
    ['preview', async () => {}],
    ['error', confirmWith(400, { error: '거절', preview: preview() })],
    ['result', confirmWith(201, importResult)],
  ]) {
    const screen = importScreen(t)
    mockFetch(200, previewOf('이전 용어'))
    await screen.pick(new File(['a'], 'first.md'))
    const picked = file()
    await screen.pick(picked)
    await prepare(screen)
    assert.ok(screen.store.state[filled])

    const before = screen.store.state
    const calls = mockFetch(200, previewOf('요청되면 안 됨'))
    for (let i = 0; i < 2; i++) {
      screen.cancel()
      assert.equal(screen.input.files.length, 1)
      assert.equal(screen.input.files[0], picked)
      assert.equal(screen.store.state, before)
    }
    assert.equal(calls.length, 0)
    // 다시 그릴 때마다 이전 리스너를 해제한다
    assert.equal(screen.input.cancelListeners, 1)
  }
})

test('파일 입력: 파일이 없는 상태에서 취소하면 오류 없이 그대로다', (t) => {
  const screen = importScreen(t)
  screen.cancel()
  assert.equal(screen.input.files.length, 0)
  assert.equal(screen.store.state, flow.INITIAL_IMPORT_STATE)
})

test('파일 입력: 크기 초과로 거절하면 입력도 비우고, 취소해도 거절한 파일이나 이전 파일이 되살아나지 않는다', async (t) => {
  const screen = importScreen(t)
  mockFetch(200, previewOf('이전 용어'))
  await screen.pick(file())
  const calls = mockFetch(200, previewOf('요청되면 안 됨'))
  await screen.pick(new File(['a'.repeat(1024 * 1024 + 1)], 'big.md'))
  for (const act of [() => {}, screen.cancel, screen.cancel]) {
    act()
    assert.equal(screen.input.files.length, 0)
    assert.match(screen.store.state.error, /1MB/)
    assert.doesNotMatch(screen.store.html(), /선택한 파일/)
  }
  assert.equal(calls.length, 0)
})

test('파일 입력: 미리보기와 확정 처리 중에는 비활성이고 고른 파일은 입력에 남는다', async (t) => {
  const screen = importScreen(t)
  const pending = deferredFetch()
  const picked = file()
  const picking = screen.pick(picked)
  assert.equal(screen.isDisabled(), true)
  pending[0](200, previewOf('취소 주문'))
  await picking
  assert.equal(screen.isDisabled(), false)

  const confirming = flow.confirmImport(7, screen.store.state, screen.dispatch, () => {})
  assert.equal(screen.isDisabled(), true)
  assert.equal(screen.input.files[0], picked)
  pending[1](201, importResult)
  await confirming
  assert.equal(screen.isDisabled(), false)
})

test('끌어다 놓기: 같은 파일을 다시 놓아도 미리보기를 다시 요청한다', async (t) => {
  const screen = importScreen(t)
  mockFetch(400, { error: '파일 오류' })
  await screen.drop([file()])
  assert.equal(screen.store.state.error, '파일 오류')

  const calls = mockFetch(200, previewOf('고친 용어'))
  const fixed = file()
  await screen.drop([fixed])
  assert.equal(calls.length, 1)
  assert.equal(screen.input.files[0], fixed)
  assert.match(screen.store.html(), /고친 용어/)
})

test('끌어다 놓기: 파일이 아니거나 브라우저가 파일을 넣지 않으면 화면과 입력이 그대로다', async (t) => {
  const screen = importScreen(t)
  await screen.drop([file()], { ignored: true })
  assert.equal(screen.store.state, flow.INITIAL_IMPORT_STATE)

  mockFetch(200, previewOf('이전 용어'))
  const picked = file()
  await screen.pick(picked)
  const before = screen.store.state
  const calls = mockFetch(200, previewOf('요청되면 안 됨'))

  // 글자나 링크를 놓으면 한순간도 비우지 않는다
  const dropping = screen.drop([])
  assert.equal(screen.input.files[0], picked)
  await dropping
  await screen.drop([new File(['b'], 'other.md')], { ignored: true })
  assert.equal(screen.input.files.length, 1)
  assert.equal(screen.input.files[0], picked)
  assert.equal(screen.store.state, before)
  assert.equal(calls.length, 0)
})

test('끌어다 놓기: 크기 초과로 거절하면 이전 파일이 되살아나지 않고, 처리 중에는 입력을 비우지 않는다', async (t) => {
  const screen = importScreen(t)
  mockFetch(200, previewOf('이전 용어'))
  await screen.pick(file())
  await screen.drop([new File(['a'.repeat(1024 * 1024 + 1)], 'big.md')])
  assert.match(screen.store.state.error, /1MB/)
  assert.equal(screen.input.files.length, 0)
  assert.equal(screen.store.state.file, null)

  const pending = deferredFetch()
  const picked = file()
  const picking = screen.pick(picked)
  const dropping = screen.drop([new File(['b'], 'other.md')])
  assert.equal(screen.input.files[0], picked)
  await dropping
  pending[0](200, previewOf('취소 주문'))
  await picking
  assert.equal(screen.store.state.file, picked)
})
