# Auto-SQL Generator (Atlas Metadata Foundation)

엑셀 테이블 정의서를 업로드해 메타데이터로 영속화하고, 이를 기반으로 **ERD 시각화**와 **로컬 LLM(Ollama) 기반 자연어 → SQL 생성**을 제공하는 메타데이터 워크벤치입니다.

> 업로드된 정의서는 `프로젝트 > 소스 파일 > 테이블 > 컬럼 > 관계` 구조로 RDBMS에 정규화 저장되며, ERD 조회와 SQL 생성의 source of truth는 세션이 아닌 DB 메타데이터입니다.

---

## 핵심 기능

- **메타데이터 적재**: `.xlsx` 테이블 정의서 업로드 → 파싱 → DB 정규화 저장 (한/영 헤더 alias 지원, 다중 파일)
- **ERD 조회**: 프로젝트 기준 테이블/컬럼/관계 조회, draw.io 임베드 시각화, 테이블 필터
- **자연어 SQL 생성**: 2단계 LLM 구조(① 관련 테이블 선별 → ② SQL 생성)로 자연어 질의를 SQL 초안으로 변환, SSE 스트리밍 출력
- **프로젝트 관리**: 생성/목록/조회, 파일 삭제, 프로젝트 초기화

## 기술 스택

| 영역 | 스택 |
|---|---|
| Backend | Spring Boot 3.5.0, Java 17, Gradle |
| Persistence | Spring Data JPA, Flyway, MySQL 8.0+(prod) / H2(local·test) |
| LLM | Ollama + gemma4 (2단계 생성, SSE 스트리밍) |
| Frontend | React 19 + Vite + TypeScript (다크모드), draw.io 임베드 |

## 아키텍처

포트/어댑터 + 유스케이스 + read model 분리 구조입니다.

```
com.autoerd
  .web              # API 입출력 계약 (ProjectController, MetadataImportController 등)
  .application      # 유스케이스 orchestration (Import/GetErd/Delete/Reset/GenerateSql)
  .domain           # 메타데이터/SQL 도메인 모델·정책 (RelationInferencePolicy 등)
  .infrastructure   # JPA, Excel(POI), Ollama 어댑터
  .readmodel/dto    # ERD 응답·SQL 컨텍스트 조립(assembler)
```

- **JPA Entity = Domain = DTO 삼중 겸용 금지**, LLM 호출은 DB 트랜잭션 밖
- 최신 업로드 우선(`MetadataConflictPolicy`), `_id` 휴리스틱 관계 추론(`RelationInferencePolicy`)

## 실행 방법

### 사전 요구

- JDK 17
- Ollama 및 `gemma4` 모델 (`ollama pull gemma4`) — SQL 생성 기능 사용 시
- (prod) MySQL 8.0+

### 로컬 실행 (H2 인메모리)

```bash
# Ollama 기동 (SQL 생성용)
ollama serve

# 앱 실행 (기본 local 프로파일, H2)
./gradlew bootRun
# → http://localhost:8880
```

빌드 시 `npmBuild`가 선행되어 React 산출물이 `src/main/resources/static`으로 출력되고 Spring Boot 정적 리소스로 서빙됩니다.

### 운영 실행 (MySQL + Flyway)

```bash
SPRING_PROFILES_ACTIVE=prod \
SPRING_DATASOURCE_URL="jdbc:mysql://<host>:3306/atlas_metadata" \
SPRING_DATASOURCE_USERNAME=<user> \
SPRING_DATASOURCE_PASSWORD=<pass> \
./gradlew bootRun
```

- `prod`는 Flyway가 `db/migration/V1__init_metadata_foundation.sql`로 스키마를 단독 관리합니다(`ddl-auto: none`).

## 주요 API

| 메서드 | 경로 | 설명 |
|---|---|---|
| POST | `/api/v1/projects` | 프로젝트 생성 |
| GET | `/api/v1/projects` | 프로젝트 목록 |
| POST | `/api/v1/projects/{id}/schemas:import` | 엑셀 업로드 |
| GET | `/api/v1/projects/{id}/files` | 파일 목록 |
| DELETE | `/api/v1/projects/{id}/files/{fileId}` | 파일 삭제 |
| POST | `/api/v1/projects/{id}/reset` | 프로젝트 초기화 |
| GET | `/api/v1/projects/{id}/erd` | ERD 조회 |
| POST | `/api/v1/projects/{id}/sql/generate` | SQL 생성 (SSE) |

## 업무 규칙 Markdown 가져오기

지정 양식의 Markdown 파일 하나로 프로젝트 업무 규칙을 한 번에 등록합니다. 양식 설명은 예시 파일 `src/main/resources/business-rules/import-template.md` 의 HTML 주석에 있고, 아래 양식 내려받기 API 가 같은 파일을 돌려줍니다.

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/v1/projects/{id}/business-rules/import/template` | 양식 예시 내려받기 (`text/markdown`) |
| POST | `/api/v1/projects/{id}/business-rules/import/preview` | 미리보기. multipart `file`. DB 는 바꾸지 않습니다 |
| POST | `/api/v1/projects/{id}/business-rules/import` | 확정. multipart `file`, `allowPartial` (`true`/`false`, 기본 `false`) |
| GET | `/api/v1/projects/{id}/business-rules/export` | 현재 규칙을 같은 양식으로 내보내기 (`text/markdown`, `business-rules-{id}.md`) |

양식 요약 (예시 값은 가상 데이터입니다):

```markdown
## 용어: 취소 주문
- 테이블: shop_order
- 조건: order_status IN ('C1', 'C2')

## 값 목록: shop_order.order_status
- C1: 고객 취소
- C2: 관리자 취소
```

- 절(`## 유형: 대상`) 하나가 규칙 하나입니다. 유형은 용어, 기본 조건, 기간 기준, 함께 쓰는 테이블, 값 목록입니다.
- 파일: `.md`/`.markdown`, UTF-8 (BOM 허용), 1MB 이하 (`app.business-rules.import.max-file-bytes`), 한 줄 4000자 이하입니다. 규칙 절이 없거나 프로젝트 상한(`app.business-rules.max-per-project`)보다 많으면 파일 전체를 거절합니다.
- 검증: 화면 등록과 같은 형식 검증과 테이블/컬럼 존재 확인을 거칩니다. 오류는 행 번호와 함께 돌려주며, 절 하나에는 첫 오류를 담되, 닫히지 않은 코드 펜스/HTML 주석 오류는 따로 더하므로 한 절에 오류가 2건일 수 있습니다 (응답 최대 200건).
- 같은 규칙: 유형별 식별 키(용어는 테이블 + 용어, 기본 조건은 테이블 + 조건식, 기간 기준/값 목록은 테이블 + 컬럼, 함께 쓰는 테이블은 두 테이블)가 기존 규칙과 같으면 내용이 같을 때 `SKIP_SAME`, 다를 때 `CONFLICT` 로 표시하고 등록하지 않습니다. 기존 규칙을 덮어쓰지 않습니다.
- 확정: 미리보기와 같은 해석을 다시 합니다. 오류나 충돌이 있으면 `allowPartial=true` 일 때만 나머지를 등록하고, 아니면 400 과 미리보기 본문을 돌려줍니다. 등록은 한 트랜잭션입니다.
- 내보내기: 내보낸 파일은 같은 양식이라 다시 가져올 수 있습니다. 예외는 다음과 같습니다. 양식으로 표현할 수 없는 값(콜론이 든 값 목록 코드, `=` 이 든 용어 값 코드, 전체를 백틱 한 쌍으로 감싼 값 등)이 있는 규칙은 절 대신 규칙 ID 를 적은 주석으로 남습니다. 식별 키가 같은 규칙이 여러 건이면 모두 내보내지만, 가져올 때 두 번째부터는 파일 안 중복 오류가 됩니다. 테이블/컬럼이 현재 메타데이터에 없는 규칙은 가져올 때 오류가 되고, 파일이 가져오기 크기 상한을 넘으면 거절됩니다. 규칙이 없으면 절 없이 안내 주석만 있는 파일입니다.
- 화면: 업무 규칙 탭의 `Markdown 가져오기` 버튼에서 파일을 고르면 미리보기(처리 표, 오류 표)를 보여 주고, 확인 후 등록합니다. 오류나 충돌이 있으면 `오류/충돌 제외하고 n건 등록` 버튼이 `allowPartial=true` 로 보냅니다.

## 테스트

```bash
./gradlew test
```

슬라이스(@DataJpaTest)·통합(@SpringBootTest)·정책·파싱·회귀 테스트를 포함합니다.

## 문서

요구사항/설계 문서(PRD, Design Walkthrough 등)는 `requirements-analysis/` 디렉터리에서 관리합니다. 이 디렉터리는 로컬 전용으로 형상관리에서 제외됩니다.
