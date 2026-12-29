// 업무 규칙 Markdown 내보내기 링크 테스트 (이슈 #36).
// businessRuleImport.test.mjs 와 같은 방식(node:test, vite ssrLoadModule, react-dom/server)이며 데이터는 모두 가상 값이다.
import { test, before, after } from 'node:test'
import assert from 'node:assert/strict'
import { fileURLToPath } from 'node:url'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { createServer } from 'vite'

const root = fileURLToPath(new URL('..', import.meta.url))
let server
let api
let view
let toast

before(async () => {
  server = await createServer({
    root,
    configFile: false,
    logLevel: 'error',
    appType: 'custom',
    server: { middlewareMode: true, hmr: false, ws: false },
    optimizeDeps: { noDiscovery: true, include: [] },
  })
  api = await server.ssrLoadModule('/src/api/businessRules.ts')
  toast = await server.ssrLoadModule('/src/hooks/useToast.tsx')
  view = await server.ssrLoadModule('/src/components/BusinessRules/BusinessRules.tsx')
})

after(async () => {
  await server?.close()
})

const renderLink = (projectId, ruleCount) =>
  renderToStaticMarkup(createElement(view.BusinessRuleExportLink, { projectId, ruleCount }))

test('내보내기 주소', () => {
  assert.equal(api.businessRuleExportUrl(7), '/api/v1/projects/7/business-rules/export')
})

test('내보내기 링크: 규칙이 0건이면 없다', () => {
  assert.equal(renderLink(7, 0), '')
})

test('내보내기 링크: 1건 이상이면 해당 프로젝트 주소의 download 링크다', () => {
  for (const [projectId, ruleCount] of [[7, 1], [8, 500]]) {
    const [, attrs, label] = renderLink(projectId, ruleCount).match(/^<a ([^>]*)>([^<]*)<\/a>$/)
    assert.equal(label, 'Markdown 내보내기')
    assert.ok(attrs.includes(`href="/api/v1/projects/${projectId}/business-rules/export"`))
    assert.match(attrs, /(^| )download=""/)
    // 접근성 이름은 글자 그대로이고 Tab 순서에서 빠지지 않는다
    assert.doesNotMatch(attrs, /aria-|tabindex/)
  }
})

test('업무 규칙 화면: 목록을 처음 불러오는 중에는 내보내기 링크가 없다', () => {
  const html = renderToStaticMarkup(
    createElement(toast.ToastProvider, null, createElement(view.BusinessRules, { projectId: 7, files: [] })),
  )
  assert.match(html, /Markdown 가져오기/)
  assert.doesNotMatch(html, /Markdown 내보내기/)
})
