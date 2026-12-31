# PullKeeper 보일러플레이트 인계

2026-12-28 기준. 개발팀 여섯 명이 이어서 만들 수 있게 지금 상태를 적었다. 켜는 방법과 코드 규칙은 아래 "개발 가이드"에 있다.

## 한눈에 보기

- 공통 코드, DB, 프로젝트 예시, 크롤러 실행까지 돌아간다. 나머지 모듈은 자리만 있다.
- **로그인은 만드는 중이다.** 토큰을 확인하는 필터, 회원가입, 로그인, 토큰 다시 받기, 로그아웃, 내 정보, 아이디와 비밀번호 찾기까지 있다. 다 만들 때까지 토큰이 없는 요청은 "개발용 회원"이 보낸 것으로 본다.
- 기준 문서는 기능명세서 v8.2, 개발 명세서 v8.3, ERD v0.16이다. 이름 PullKeeper는 아직 확정이 아니다.

## 공통 항목

모든 모듈이 함께 쓴다. 고치면 모두에게 영향이 가므로 바꾸기 전에 팀에 알린다.

### 서버 (`backend/app/src/main/java/com/pullkeeper`)

| 항목 | 쓰는 법 | 위치 |
|---|---|---|
| 성공 응답 | `ApiResponse.ok(값)`으로 감싼다. 응답은 `{ "data": ... }` | `common/response/ApiResponse` |
| 오류 내기 | `throw new BusinessException(ProjectErrorCode.PROJECT_NOT_FOUND)` | `common/exception/BusinessException` |
| 오류 응답 | 자동으로 `{ "error": { "code", "message" } }`가 된다. 직접 만들지 않는다 | `common/exception/GlobalExceptionHandler` |
| 오류 코드 | 자기 모듈의 `XxxErrorCode`에 더한다. 함께 쓰는 것은 `CommonErrorCode`에 있다 | 모듈마다 하나 |
| 입력 확인 | 요청 `dto`에 `@NotBlank` 등을 붙이고 컨트롤러에서 `@Valid`로 받는다 | `project/dto/ProjectCreateRequest` 참고 |
| 로그인한 회원 | 컨트롤러에서 `@CurrentUser User me`로 받는다 | `auth/security/CurrentUser` |
| 내 프로젝트인지 확인 | `projectAccess.requireOwned(projectId, me.getId())`. 남의 것이면 404 | `project/service/ProjectAccess` |
| 역할과 테스트 계정 읽기 | `targetRoleReader.activeRoles(projectId)`. 실행 중에는 `findRoles(실행 기록의 역할과 계정 번호)`. 대기 중에 역할이 바뀔 수 있어 `activeRoles`를 쓰지 않는다 | `project/service/TargetRoleReader` |
| 실행 상태 바꾸기 | `CrawlRunRecorder`만 쓴다. 지금 상태를 확인하고 바꿔서 취소한 실행이 덮이지 않는다 | `crawl/service/CrawlRunRecorder` |
| 계정 비밀번호 암호화 | `AccountPasswordCipher`. 푼 값을 응답이나 로그에 넣지 않는다 | `common/crypto` |
| 공개 주소, 필터 | 로그인 없이 열 주소만 `PUBLIC_AUTH_PATHS`에 더한다 | `auth/security/SecurityConfig` |
| API 문서 | 켜면 저절로 만들어진다. 컨트롤러에 `@Tag`, `@Operation`을 붙인다 | Swagger |

### DB와 실행 환경

| 항목 | 내용 | 위치 |
|---|---|---|
| 테이블 | ERD v0.16의 23개. V1은 ERD v0.8이고 V2가 v0.16에 맞추고 V3이 화면별 응답 코드를 더한다. 바꿀 때는 새 파일 `V4__설명.sql`을 만든다 | `backend/app/src/main/resources/db/migration` |
| 엔티티 | 23개. 주인 모듈에 있고 다른 테이블은 번호(Long)로만 가리킨다 | 모듈마다 `entity` |
| 비밀값 | `node scripts/init-env.mjs`가 만든다. `.env`는 올리지 않는다 | `.env.example`, `scripts` |
| MySQL, Redis | Docker로 켠다. Redis에는 로그인 실패 횟수와 잠금, refresh token, 비밀번호 재설정 토큰, 메일을 보낸 횟수를 둔다. Redis가 꺼져 있으면 로그인이 안 된다 | `docker-compose.yml` |
| 메일 | `BackgroundMailer.send`로 보낸다. 응답한 뒤에 나가고, 실패해도 로그에만 남는다. 로컬에서는 Mailpit이 받아 실제로 나가지 않는다 | `common/mail` |
| 테스트 | 임시 MySQL로 도는 테스트 6개 | `PullKeeperFlowTest` |

### 화면 (PullKeeper_FE 레포의 `src`)

| 항목 | 쓰는 법 | 위치 |
|---|---|---|
| 서버 호출 | `api.get`, `api.post` 등을 쓴다. 오류는 `ApiError`로 온다 | `api/client.ts` |
| 버튼, 입력칸 | `Button`, `Field` | `components` |
| 로딩, 빈 화면, 오류 | `Loading`, `Empty`, `Failed` | `components/States.tsx` |
| 사이드바 | 접은 상태를 기억한다 | `layout/AppLayout.tsx` |
| 프로젝트 탭 | 구조 파악부터 보고서 생성까지 여섯 개 | `features/project/ProjectLayout.tsx` |
| 색 | 여기서 한 번에 바꾼다 | `index.css` |

## 모듈별 상태와 담당

| 모듈 | 있는 것 | 만들 것 | 담당 |
|---|---|---|---|
| 로그인 `auth` | 회원 엔티티, `@CurrentUser`, 토큰 확인 필터, 회원가입, 로그인, 토큰 다시 받기, 로그아웃, 내 정보, 아이디와 비밀번호 찾기 API(AUTH-001~008), 임시 회원 | 임시 회원 제거, 아이디와 비밀번호 찾기 화면 | 정세진(서버), 황지영(화면) |
| 프로젝트 `project` | PROJ-001~004, 006, 007, 목록과 만들기 화면. 새 기능의 본보기로 넣었다 | 나머지 PROJ, 설정과 대시보드 화면 | 정세진(서버), 황지영(화면) |
| 구조 파악 `crawl` | CRAWL-001~003, 대기열, 엔진 실행과 중단 | 구조 파악 화면 | 구본영(서버), 황지영(화면) |
| 결과 저장 | 화면, 화면 진입 판정, API, 역할별 권한 저장 (`view/service/CrawlResultSaver`), 요청과 응답, 화면이 부른 API, 탐침과 역할을 바꿔 다시 부른 요청과 응답 저장 (`ExchangeSaver`), 데이터의 주인 저장 (`ResourceOwnerSaver`), 화면 이동 저장 (`ScreenEdgeSaver`) | | 이승혁 |
| API 시각화 `view` | 엔티티 12개, 오류 코드, 상단 요약, 화면 목록과 상세, 화면 이동 선, 캡처 조회, 화면 이름 저장, API 목록과 상세 API, 엑셀과 Postman 파일 내보내기, 이전 실행과 비교 (VIEW-001~008, 011~013) | 나머지 VIEW API, 화면 지도, API 목록 | 이승혁, 정세진(서버), 박한나(지도), 정현준(API 목록) |
| 수동 진단 `diagnosis` | 엔티티 2개, 빈 컨트롤러와 서비스 | DIAG-001~013 | 정세진(서버), 화면은 확인 필요 |
| 자동 진단 `diagnosis` | 빈 컨트롤러와 서비스 | 기획과 테이블부터 | 미정 |
| 증적 관리 `evidence` | 빈 컨트롤러와 서비스 | 기획과 테이블부터 | 미정 |
| 보고서 `report` | 빈 컨트롤러와 서비스 | 기획과 테이블부터 | 미정 |

## 로그인 담당이 알아야 할 것

1. 토큰을 확인하는 필터는 `JwtAuthFilter`로 넣었다. 인증의 이름 칸에 `users.public_id`를 넣으므로 `@CurrentUser`를 쓰는 다른 코드는 고칠 것이 없다.
2. 회원가입, 로그인처럼 로그인 없이 여는 주소는 `SecurityConfig`의 `PUBLIC_AUTH_PATHS`에 더했다.
3. 화면은 PullKeeper_FE의 `api/client.ts`에 토큰을 붙이고 `AppLayout.tsx`에 로그인 확인을 넣는다. 자리는 주석으로 표시했다.
4. 로그인 화면까지 끝나면 `DevUserFilter`, `.env.example`의 `DEV_USER`, `application.yaml`의 `dev-user`를 지운다. 개발용 회원으로 만든 데이터는 `docker compose down -v`로 지운다.

토큰을 만들고 확인하는 `JwtProvider`, `JwtAuthFilter`와 비밀번호 해시 설정(`PasswordEncoder`)은 넣어 두었다. 토큰 서명 키 `JWT_SECRET`은 `DEV_USER`를 켠 서버에서는 비워 두어도 된다.

**`DEV_USER`를 켠 서버를 다른 사람이 접속할 수 있는 곳에 올리지 않는다.** 누구나 회원으로 들어온다. 기본은 꺼져 있고, `.env.example`로 만든 로컬 설정에서만 켜진다. 서버도 내 컴퓨터에서만 열리게 해 두었다.

## 알려진 문제

1. **엔진을 고친 뒤 Juice Shop에서는 아직 돌려 보지 않았다.** PushMe는 엔진만 따로 전체 실행 모드로 돌려 API 101개가 모두 나왔다(1326초, 성공 응답 99개). 안전 모드와 제외 범위는 작은 확인용 웹에서만 확인했다.
2. **PushMe가 아닌 웹에서 엔진이 멈출 수 있다.** 서버가 끄고 실패로 표시하지만 원인은 고치지 않았다. 자세한 내용은 아래 "구조 파악 엔진"에 있다.
3. **실행이 끝나는 순간 DB가 끊기면 "진행 중"으로 남는다.** 서버를 다시 켜면 실패로 정리된다. 그때까지 그 프로젝트는 새로 실행할 수 없다.
4. **화면에는 자동 테스트가 없다.**

## 확인한 것과 못 한 것

- 확인: 백엔드 테스트 6개, 화면 빌드, 새로 받은 상태에서 켜서 프로젝트 만들기, 작은 확인용 웹에 진짜 엔진을 안전 모드와 전체 실행 모드로 실행.
- 못 함: 서버에 연결한 상태로 PushMe와 Juice Shop 실행. 맥과 리눅스에서 켜기.

## 정해야 할 것

- 이름 PullKeeper 확정. 이름은 자바 패키지에도 들어가 나중에 바꾸기 번거롭다.
- 자동 진단 결과, 증적, 보고서의 테이블. 제안은 이 문서 끝에 있다.
- 문서에 없어 임의로 정한 것(Flyway, Swagger, 브랜치 규칙, 포트 등). 목록은 아래 "가정"에 있다.

## 개발 가이드

### 처음 켜기

백엔드 레포다. 화면은 [PullKeeper_FE](https://github.com/Some-Push-and-Pull/PullKeeper_FE)에 있다.

필요한 것: Docker Desktop, Java 17 이상, Node 20.19 이상이나 22.12 이상. Maven은 깔지 않아도 된다.

레포 맨 위에서 비밀값을 만들고 MySQL, Redis, 메일 확인 도구를 켠다.

```powershell
node scripts/init-env.mjs
docker compose up -d --wait
```

서버를 켠다. 테이블은 서버가 처음 켜질 때 저절로 만들어진다.

```powershell
cd backend
.\mvnw.cmd -pl app spring-boot:run
```

화면까지 보려면 서버를 켜 둔 채로 PullKeeper_FE를 켠다.

| 주소 | 무엇 |
|---|---|
| http://localhost:5174 | 화면 (PullKeeper_FE를 켰을 때). 로그인이 아직 없어 바로 프로젝트 목록이 열린다 |
| http://localhost:8090/api/swagger-ui.html | API 문서 (Swagger) |
| localhost:3307 | MySQL. 사용자와 DB 이름은 `pullkeeper`, 비밀번호는 `.env`에 있다 |
| http://localhost:8025 | 서버가 보낸 메일 (Mailpit). `docker compose up -d --wait`로 함께 켜진다 |

포트가 겹치거나 윈도우가 막아 둔 포트라는 오류(`ports are not available`)가 나면 `.env`에서 바꾸고 다시 켠다. 데이터를 모두 지우고 처음부터 하려면 `docker compose down -v`를 쓴다.
`.env`를 새로 만들면 예전 DB의 비밀번호와 맞지 않으므로 그때도 이 명령을 먼저 쓴다.

### 구조

기능별 모듈로 먼저 나누고, 모듈 안에서 계층으로 나눈다. 서버는 하나다.

```
backend/app/src/main/java/com/pullkeeper/
  common/      공통 응답, 예외 처리, 암호화, 설정
  auth/        1장 로그인 (회원 엔티티, 회원가입, 로그인, 토큰 다시 받기, 로그아웃, 토큰 확인, 로그인한 회원 확인, 아이디와 비밀번호 찾기)
  project/     2장 프로젝트 (PROJ-001~004, 006, 007 완성. 새 기능의 본보기)
  crawl/       2.4장 구조 파악 실행 (CRAWL-001~003 완성. 화면은 없음. 결과 저장은 view에 있음)
  view/        4장 화면과 API 보기 (엔티티와 오류 코드, 결과 저장, 상단 요약, 화면 조회와 이름 저장, API 목록과 상세, 엑셀과 Postman 파일, 이전 실행과 비교 VIEW-001~008, 011~013)
  diagnosis/   5장 수동 진단, 자동 진단 (틀, 수동 진단 엔티티)
  evidence/    6장 증적 관리 (틀)
  report/      7장 보고서 생성 (틀)
backend/app/src/main/resources/db/migration/   테이블 SQL
backend/crawler/                               구조 파악 엔진 (따로 실행되는 jar)
```

모듈 안은 `controller → service → repository → entity` 순서로만 부른다. 요청과 응답은 `dto`에 둔다.

#### 지킬 것

1. **엔티티는 응답으로 내보내지 않는다.** 반드시 `dto`로 바꾼다. 비밀번호 같은 칸이 새는 것을 막는다.
2. **엔티티는 주인 모듈에만 둔다.** 다른 모듈의 데이터는 그 모듈의 서비스로 받는다. 다른 테이블은 객체가 아니라 `Long projectId`처럼 번호로 가리킨다.
3. **프로젝트 데이터를 쓰는 기능은 `ProjectAccess.requireOwned`부터 부른다.** 남의 프로젝트는 없는 것과 똑같이 404다.
4. **오류는 `throw new BusinessException(...)` 하나로 낸다.** 코드와 문구는 자기 모듈의 `XxxErrorCode`에 추가한다. 응답 모양은 `GlobalExceptionHandler`가 맞춘다.
5. **이미 합쳐진 SQL 파일은 고치지 않는다.** 테이블을 바꿀 때는 `V4__설명.sql`처럼 새 파일을 만들고 엔티티도 함께 고친다. 둘이 다르면 서버가 켜지지 않는다. 번호가 겹치지 않게 만들기 전에 팀에 알린다.

#### 새 기능 만드는 순서

기능 하나를 서버부터 화면까지 한 사람이나 한 짝이 끝까지 만들고 레포마다 PR 하나로 올린다. `project`를 그대로 따라 하면 된다.

1. `dto`에 요청과 응답을 명세서와 같은 이름으로 만든다. 입력 확인은 `@NotBlank` 같은 표시로 한다.
2. `repository`, `service`, `controller`를 만든다. 나는 `@CurrentUser User me`로 받는다.
3. 로그인하지 않아도 되는 주소일 때만 `SecurityConfig`를 고친다. 기본은 모두 로그인이 필요하다. 지금은 `.env`의 `DEV_USER=true` 때문에 토큰이 없으면 개발용 회원으로 통과하고, 잘못된 토큰을 보내면 401이다.
4. `PullKeeperFlowTest`처럼 실제 DB로 테스트를 쓴다.
5. 화면은 PullKeeper_FE의 `features/모듈`에 `xxxApi.ts`(타입과 훅)와 화면 파일을 만들고 `main.tsx`에 주소를 넣는다.

### 올리기 전에 확인

```powershell
cd backend
.\mvnw.cmd -pl app test
```

테스트는 임시 MySQL을 따로 켜므로 Docker가 켜져 있어야 한다. 개발용 데이터는 건드리지 않는다.

### 구조 파악 엔진

엔진은 한 번 빌드해 두면 서버가 알아서 실행한다. 첫 빌드 때만 크로미움도 받는다.

```powershell
cd backend
.\mvnw.cmd -pl crawler package
java -cp crawler/target/crawler.jar com.microsoft.playwright.CLI install chromium
```

그다음 서버를 켜고 Swagger에서 `CRAWL-001`을 부르면 시작하고, `CRAWL-003`으로 진행 상황을 본다. 화면은 아직 없다.

- **실행할 수 있는 웹:** `.env`의 `RUNNABLE_HOSTS`에 적은 호스트만 된다. 허락받은 실습용 웹만 넣는다.
- **순서:** 한 번에 하나만 돌고 나머지는 대기한다 (`CrawlWorker`).
- **중단:** 90분이 넘거나, 크롤 중에 10분 동안 기록이 없으면 엔진과 크로미움을 끄고 실패로 표시한다 (`CrawlEngine`). 시간은 `application.yaml`에서 바꾼다.
- **접속할 수 없는 웹:** 수집이 끝날 때까지 대상 웹이 한 번도 답하지 않으면 엔진이 `status.json`의 `error`에 이유를 적고 오류로 끝난다. 서버는 그 이유로 실패 처리하고 이전 결과를 그대로 둔다. 401이나 500처럼 오류로라도 답하면 실패로 보지 않는다.
- **결과:** 사용자 폴더의 `pullkeeper-results`에 실행마다 폴더가 생긴다. 토큰이 그대로 들어 있으니 팀 밖으로 보내지 않는다. 비밀번호가 든 `config.json`은 실행이 끝나면 지운다.

**남은 일**

1. 결과 저장: `view/service/CrawlResultSaver`가 화면, API, 역할별 권한을, `ExchangeSaver`가 요청과 응답, 역할을 바꿔 다시 부른 응답, 화면이 부른 API와 응답 코드, 공통 요청 표시를 저장한다. 본문은 결과 폴더의 `bodies`에 파일로 두고 DB에는 경로만 적는다. 화면 목록과 진입 판정은 `screen-access.json`에서 읽는다. 화면 이동은 `ScreenEdgeSaver`가 `screen-edges.json`에서 읽어 저장하고, 파일이 없으면 건너뛴다. 완료 표시와 마지막 성공 실행 바꾸기는 `CrawlRunRecorder.finish`가 함께 한다.
2. 구조 파악 화면: PullKeeper_FE의 `features/crawl/CrawlPage.tsx`.

**보내도 되는 요청은 `crawler`의 `Guard.java` 한 곳에서 정한다.** 브라우저, 다시 부르기, 탐침이 모두 여기를 지난다. 막은 요청은 결과 파일에 `held: true`와 `blockReason`으로 남는다.

| 이유 | 막는 것 |
|---|---|
| `EXCLUDED` | 진단 제외 범위. 두 모드 모두 어떤 요청도 보내지 않는다. `/admin/system/*`는 그 아래 전부, `/admin`은 그 주소 하나 |
| `DANGEROUS` | 결제, 원래 있던 데이터의 삭제, 등록한 계정의 비밀번호 변경과 탈퇴 |
| `SAFE_MODE` | 안전 모드에서 조회가 아닌 요청. 로그인과 토큰 갱신은 보낸다 |

- **도구가 만든 데이터만 삭제:** 만드는 요청의 응답에 나온 번호와, 조회에서 도구가 넣은 제목(`apimapper...`)이 보인 번호를 기억했다가 맞을 때만 보낸다. 만든 것의 아래에 있는 것(만든 문서의 버전, 만든 조직의 구성원)도 보낸다. 만들기 전에 이미 보였거나 고치기만 한 것, 사람 계정, 알 수 없는 번호는 보내지 않고 기록만 한다.
- **캡처:** 창 크기 1280 × 800으로 끝까지 찍어 `screens/역할/경로 틀.png`로 저장하고, 윗부분을 줄인 344 × 215 사진을 옆에 `_thumb.jpg`로 둔다. 결과 파일에는 원본 경로만 적는다. 화면이 다 뜬 뒤, 누르거나 입력하기 전에 찍는다. 10초가 지나면 그때 찍는다. 화면을 내려야 불러오는 그림(`loading="lazy"`)은 찍기 직전에 불러오고 3초까지 더 기다린다. CSS로 천천히 나타나는 화면은 다 나타난 모습으로 찍는다. 스크립트로 늦게 불러오거나 나타나는 것은 빠지거나 흐리게 찍힐 수 있다. 처음 뜨는 alert와 안내 창은 닫고 찍는다. 높이는 16,000픽셀까지다. 없는 화면(404)은 찍지 않고 `03-crawls.json`의 `notFound`에 이름만 남긴다. 접근 거부(403) 화면은 찍는다.
- **데이터의 주인:** 요청 기록에서 찾아 `resource-owners.json`에 적는다. 만든 요청(POST)의 응답에 나온 번호는 그 계정을 `CONFIRMED`로, 만드는 것을 못 본 번호는 GET으로 본 계정마다 `ESTIMATED`로 적는다. 역할을 바꿔 다시 부른 POST도 `CONFIRMED`에 쓴다. POST를 보내기 전에 GET으로 이미 본 번호는 고치거나 지운 것으로 보고 `CONFIRMED`에서 뺀다(`POST /documents/update`). 다시 부른 GET과 진입 판정을 하려고 연 화면은 `ESTIMATED`에 쓰지 않는다. 번호(`resourceKey`)에는 바로 위 대상도 적는다(`/orders/1024/items/1`이면 `order/1024/1`, 위가 없으면 `3`처럼 번호만). 규칙은 `Owners.java`에 있고, 번호를 읽는 방법은 `Guard.java`의 `Owned`와 같다.
- **놓쳤을 수 있는 것:** `missing-estimate.json`에 적는다(DB에는 넣지 않는다). JS와 문서에 있는데 화면이 부르지 않은 주소(401과 로그인 이동을 뺀 나머지 역할이 모두 404면 뺌), 한도에 걸려 열지 못한 화면과 누르지 못한 요소, 막힌 폼, 1분마다 새로 찾은 API 수가 들어 있다. `saturatedAt`은 마지막 새 API 뒤로 5분이 지난 때이고, 그 전에 다 보고 끝났으면 끝난 때다. 한도에 걸린 역할이 있으면 비운다. JS에 없는 API는 여기에도 나오지 않는다 (`Missing`). **한계:** `/users`, `/orders`처럼 API 주소에 공통 접두사가 없는 웹은 JS에서 찾은 주소가 후보에 나오지 않는다(`Normalize.unobserved`). 이때는 공개 API 문서의 주소만 후보가 된다.
- **화면 진입 판정:** 모든 역할의 크롤이 끝나면, 역할마다 아직 열지 않은 화면을 열어 `screen-access.json`에 역할과 화면마다 한 줄씩 적는다. 규칙은 `ScreenAccess.java`에 있다. `?` 뒤만 다른 화면은 한 줄로 합치고, 열어 본 역할 모두에서 404인 화면은 뺀다. 제외 범위의 화면은 열지 않으므로 목록에도 없다. 404는 다른 역할에서 열린 바로 그 주소일 때만 접근 거부로 추정한다. 비로그인의 로그인 화면은 다른 계정이 로그인할 때 찾은 주소와 글로 알아본다. 거부 문구는 `profiles/general.json`의 `deniedWords`에 더한다. 권한을 다루는 정상 화면도 걸리지 않게 거부 문장으로 적는다.
- **화면 이동:** `screen-edges.json`에 역할마다 화면에서 화면으로 가는 이동을 적는다. 화면에 보이는 링크는 누르지 않아도 적고, 누르거나 제출해서 주소가 바뀐 것도 적는다. 도착 화면은 진입 판정의 결과를 따른다. 404나 범위 밖이면 버리고, 로그인 화면이나 막힌 화면이면 `isRedirect`다. 주소와 글자가 같은 링크가 연 화면의 절반 이상, 최소 3개에 있으면 `viaGlobalMenu`다. 상태 변경과 삭제 단계에서 넘어간 화면은 적지 않는다. 규칙은 `Edges.java`에 있다. DB 저장은 `ScreenEdgeSaver`가 한다.
- **판정하려고 연 화면의 요청:** `03-exchanges.json`에는 `load`로 남지만 `inventory.json`에는 세지 않는다. 세면 낮은 역할이 원래 쓰던 API로 보여 권한 의심 표시가 사라진다.
- **404 화면의 모양:** 역할마다 없는 주소를 한 번 열어 `status-404.json`에 적는다. 구조 해시는 기록만 하고 비교에는 도착한 주소와 글을 쓴다.
- **시간과 크기:** 응답을 받은 요청에는 `timeMs`(밀리초), `resSizeBytes`(자르기 전 바이트), `resTruncated`가 있다. `03-exchanges.json`, `04-probe-exchanges.json`, `inventory.json`의 `samples`, 다시 부른 `04-replay.json`의 역할별 칸에 적는다. 막은 요청은 응답이 없어 적지 않는다.
- **다시 부른 요청과 응답:** `04-replay.json`의 `results[].roles`에 `url`, `reqHeaders`, `postData`, `resHeaders`, `resBody`를 적는다. 토큰과 쿠키는 자르지 않는다. 앞 18자로 자르는 것은 `inventory.json`의 헤더뿐이다. `bodySample`은 뺐다. 같은 직급의 다른 계정이 본 주소를 부른 줄은 `peer: true`이고, 이때 `key`가 같은 줄이 여러 개일 수 있다.
- **부른 화면과 동작:** 요청마다 `page`에 부른 화면, `action`에 `load`(진입), `click:`, `submit:`, `login`을 적는다. 요청이 나갈 때 떠 있던 화면을 따르므로, 버튼을 눌러 다른 화면으로 넘어간 뒤 그 화면이 부른 요청은 넘어간 화면의 `load`다. 모달이 부른 요청은 모달을 연 화면에 적는다.
- **요청 간격:** 429나 503이 오면 `Retry-After`만큼(60초까지), 없으면 1초부터 두 배씩(30초까지) 기다린다. 조회만 3번까지 다시 보내고, 화면이 부른 조회가 막혔으면 화면을 다시 연다. 저장 요청은 다시 보내지 않는다. 호스트별 기록은 `throttle.json`에 있다. 속도 제한이 없는 웹은 설정의 `replay.simulate429`에 5를 적으면 조회 5번에 한 번, 모두 30번까지 429를 흉내 낸다.
- **로그인 요청:** `action`이 `login`이고 `page`는 로그인 화면이다.
- **주소를 짐작해 찾은 API:** `inventory.json`에 `probed: true`로 들어간다. 요청과 응답은 `04-probe-exchanges.json`에 있지만 화면이 부른 것이 아니라 `pages`는 비어 있다. 있는 것으로 확인되면 역할별 404와 500번대 응답도 남긴다. 403만 온 것도 있는 API로 보고 남긴다. 401이나 500번대만 오면 있는지 알 수 없어 `04-replay.json`의 `probes`에 `exists: false`, `inconclusive: true`로 적는다. 그 전에 다른 번호를 넣은 주소도 불러 본다. 서버는 `04-probe-exchanges.json`에 JSON 응답이 있어 확인된 API만 저장한다 (`view/service/ProbeCalls`). 401이나 500번대만 받은 것은 저장하지 않는다.
- **기록 상태:** `inventory.json`의 API마다 `recordState`를 적는다. 응답까지 있으면 `FULL`, 막아서 요청만 있으면 `REQUEST_ONLY`다. 자바스크립트 파일이나 katana에서 주소만 찾은 것은 `04-replay.json`의 `probes`에 `ADDRESS_ONLY`로 적고, 막아서 부르지 않았으면 `blockReason`도 적는다. 404인 주소와 사전으로 만들었는데 막힌 주소에는 적지 않는다. 열려다 막은 화면(`/account/withdraw` 등)은 `03-exchanges.json`에만 남고 API로 세지 않는다.
- **폼 제출:** 제출한 폼마다 `forms.json`에 넣은 값, 나간 요청, 응답 코드, 오류 메시지, 결과를 적는다(DB에는 넣지 않는다). 처음 한 번에 더해 두 번까지 다시 제출하고, 첫 번째 다시 제출은 오류가 가리킨 칸만, 두 번째는 모든 칸을 바꾼다. 가리킨 칸을 못 찾으면 첫 번째부터 모두 바꾼다. 비밀번호 폼, 500번대, 안전 모드는 한 번만 제출한다. 401과 403은 요청이 나간 것이라 `SENT`로 적는다. 서버가 200으로 오류 화면을 다시 주면 `SENT`이고 메시지만 남는다. 역할 표시(`role=combobox`)가 없는 드롭다운은 이름이 select, dropdown, combo, picker이고 고르라는 말이나 `aria-expanded`가 있을 때만 연다.
- **원문 저장(HAR):** 역할마다 `har/{역할 이름}/{순서}.har`와 본문 파일을 만든다(DB에는 넣지 않는다). 브라우저를 새로 열 때마다 순서가 하나씩 늘어난다. 폴더 이름에 쓸 수 없는 글자는 `_`로 바꾼다. 닫기 전에 끝나지 않은 요청을 5초까지 기다린다. 본문이 5MB를 넘으면 앞부분만 남기고 `_truncated`를 적으며 `size`는 원래 크기다. 저장하는 동안에는 `{순서}.part` 폴더에 두고, 비밀번호를 가린 뒤 옮긴다. 가리지 못하면 원문을 지운다. 세션, 토큰, 쿠키는 가리지 않는다. `har-check.json`에는 브라우저가 보낸 요청 수와 HAR의 요청 수, 빠진 요청을 적는다. 엔진이 브라우저 없이 보낸 요청과 권한 재검증 직전의 로그인은 들어 있지 않다.
- **범위 밖:** 호스트 이름이 같으면 포트가 달라도 안이다. 같은 도메인의 다른 주소는 API만 보낸다. 나머지는 막고 `blockedHosts`와 결과 폴더의 `blocked-requests.json`에 남긴다. 글꼴, 스타일, 스크립트, 그림 파일은 막지 않는다.
- **수집 설정:** 사이트 종류를 보고 `crawler/profiles/site-*.json`에서 고른다. SPA면 `spa`, 모르면 `hybrid`이고, 지금은 무엇을 골라도 SPA 설정으로 실행한다. 고른 것과 이유, 실제로 쓴 것은 `01-fingerprint.json`의 `siteProfile`, `siteProfileReason`, `appliedProfile`에 적는다. 실행 설정(`config.json`)에 직접 적은 값이 먼저다. 종류별 설정 파일을 읽지 못하면 엔진의 기본값으로 이어 가고, 로그에 남기고 `appliedProfile`을 비운다. 첫 주소가 다른 주소로 넘어가면 따라가서 판별하고 도착한 주소를 `landed`에 적는다.
- **기술 스택:** `01-fingerprint.json`의 `techStack`에 이름과 근거, `versionLeaks`에 버전이 보이는 헤더, `errorPage`에 오류 페이지 응답을 적는다. 오류 페이지는 `/api/pullkeeper-not-found`를 1번 불러서 본다. 규칙은 `TechStack.java`에 있다. 서버의 `CrawlResultSaver`가 사이트 유형과 함께 `crawl_runs`의 `site_type`, `tech_stack_json`에 저장하고, 파일이 없으면 비워 둔다.
- **공개 API 문서:** `01-fingerprint.json`의 `apiDocs`에 문서 주소마다 응답 코드와 결과를 적는다. `FOUND`(문서 확보), `RESTRICTED`(접근 제한), `UNKNOWN`(확인 불가), `GRAPHQL`, `NONE`(없음) 중 하나다. 401과 403은 없는 주소의 응답 코드와 다를 때만 `RESTRICTED`다. `/api` 아래는 `/api/pullkeeper-not-found`, 나머지는 `/pullkeeper-not-found`와 견준다. GET으로 20번까지만 부르고, 뒤의 주소도 필요하면 한 번 불러 20번 안에 센다. 문서에 적힌 API 주소는 `02-discovered.json`의 후보(`kind`는 `api-doc`)로 넘기고, 있는지는 다시 부르기 단계에서 확인한다. `/actuator` 아래는 문서나 자바스크립트에 적혀 있어도 `mappings` 말고는 부르지 않는다. 다시 부르기 단계에서 단어를 붙여 만든 주소도 같다. 있는지 견줄 때는 `/actuator/zz`로 시작하는 없는 이름을 부를 수 있다. 로그인 없이 열린 주소는 `wellKnown`에도 적는다. 규칙은 `ApiDocs.java`에 있다.
- **비밀번호:** 파일에 쓰기 직전에 `[가림:비밀번호:길이]`로 바꾼다 (`Mask.java`). 토큰과 쿠키는 그대로 둔다.
- **일회용 계정:** 체크한 계정이 있으면 그 계정마다 차례로, 없으면 모든 역할의 화면을 둘러본 뒤 새로 가입해서 비밀번호 변경, 로그아웃, 탈퇴를 실행한다. 전체 실행 모드에서만 한다. 체크한 계정은 실행한 뒤 쓸 수 없으므로 다시 등록해야 한다.

**아직 막지 못하는 것**

- 전체 실행 모드는 원래 있던 데이터를 지우지 않지만 고칠 수는 있다. PushMe에서 문서와 일정 제목, 계정의 직급이 바뀌었다. 관리자가 초기화 요청을 승인하는 버튼도 눌러서 등록한 계정의 비밀번호가 바뀌었다. 고객 웹에서 전체 실행 모드를 쓰기 전에 막아야 한다.
- 열 수 없는 글로만 들어가 본 화면은 다른 글에서는 열리더라도 `notFound`에 들어갈 수 있다. PushMe의 문서 비교 화면에서 두 계정이 그랬다.
- 전체 실행 모드의 실시간 통신(`transport=polling`) 저장 요청은 막지 않는다.
- 화면이 fetch로 부른 주소를 서버가 제외 범위로 다시 보내면 따라가지 않는다(`Util.hops`). 제외 범위를 적었을 때만 검사하고, 옮겨 간 주소의 조회는 확인하느라 두 번 나간다. 파일 올리기(multipart), 실시간 응답(`text/event-stream`), 파일 이름으로 끝나는 주소에서 시작한 이동은 검사하지 못한다. 저장 요청을 그대로 옮기는 307, 308은 첫 주소만 검사하고, 막으면 결과 파일이 아니라 로그에만 남는다. 삭제나 로그아웃 주소로 옮기려 한 것도 막고 로그에만 남긴다.
- 제외 범위를 적지 않은 전체 실행 모드에서는 웹소켓을 검사하지 않는다. 안전 모드에서는 웹소켓을 서버로 잇지 않는다.
- 비밀번호가 8자보다 짧거나 글자나 숫자로만 되어 있으면 다른 낱말과 구분할 수 없어, 요청과 응답 안에 홀로 쓰인 자리만 가린다.

엔진 점검: `java -cp "crawler/target/crawler.jar;crawler/target/test-classes" apimapper.SelfTest`

**알려진 문제:** PushMe가 아닌 웹에서는 오류 없이 크롤이 멈출 수 있다. Juice Shop에서 나타났다. 응답 본문을 읽을 때 제한 시간이 없어서 생긴 것으로 보인다.
고친 코드가 있지만 컴파일만 확인했고 돌려 보지 않아 여기에는 넣지 않았다. 프로젝트 공유 폴더의 `handoff/자바엔진_멈춤수정_미검증`에 있다. 2.4 담당자가 적용한 뒤 PushMe의 API 101개가 그대로 나오는지, Juice Shop이 끝까지 도는지 확인한다.
그때까지는 서버가 멈춘 엔진을 끄고 실패로 표시한다.

### 레포에 올리지 않는 것

`.env`, 엔진의 `config.json`, 실행 결과(`out`, `runs`, `results`), 테스트 계정, 대상 사이트의 토큰이나 화면 사진. `.gitignore`에 넣어 두었지만 올리기 전에 `git status`로 한 번 더 본다.

### 가정

문서에 없어서 정해 둔 것이다. 팀에서 다르게 정하면 바꾼다.

| 항목 | 정한 값 |
|---|---|
| 이름 | 와이어프레임에 있는 PullKeeper. 자바 패키지는 `com.pullkeeper` |
| 버전 | Java 17, Spring Boot 4.0, MySQL 8.0, Redis 7, Maven, React 19, Vite, Tailwind 4 |
| 구조 파악 엔진 | 자바판. 자바로 확정한다는 결정은 아직 없다 |
| 테이블 변경 | Flyway |
| API 문서 | Swagger. `.env`에서 켠 로컬에서만 열린다 |
| 다른 테이블 참조 | 엔티티끼리 잇지 않고 번호(Long)로만 가리킨다. DB에는 외래 키가 있다 |
| 엔진이 멈췄다고 보는 기준 | 크롤 단계에서 10분 동안 기록이 없을 때. 다른 단계는 90분 상한만 본다 |
| 글자 비교 | DB가 대소문자를 구분한다 (`utf8mb4_0900_as_cs`) |
| 대상 계정 비밀번호 | 최대 120자 |
| 포트 | MySQL 3307, Redis 16379, 서버 8090, 화면 5174 |
| 로그인 전 임시 회원 | `DEV_USER=true`면 토큰이 없는 요청을 개발용 회원이 보낸 것으로 본다. 기본은 꺼짐. 서버는 내 컴퓨터에서만 열린다 |
| 브랜치 | `main`에서 `feat/2.4.1-start-crawl`처럼 나누고 하루나 이틀 안에 합친다 |
| PR | 제목은 `[2.4.1] 구조 파악 시작`. 한 명이 확인하고 파트장이 합친다 |
| 화면 색 | 와이어프레임을 보고 어림한 값. PullKeeper_FE의 `index.css`에서 한 번에 바꾼다 |

### ERD에 더 필요한 것 (제안)

아래 테이블이 없어 엔티티를 만들지 않았다. 칸은 기획이 정해진 뒤에 확정한다.

| 모듈 | 필요한 테이블 | 담을 것의 예 |
|---|---|---|
| 자동 진단 | 진단 실행, 진단 결과 | 프로젝트, 진단 항목, 대상 API, 판정, 심각도, 근거 요청과 응답 |
| 증적 관리 | 증적 | 프로젝트, 어느 진단에서 나왔는지, 종류, 파일 위치, 설명, 만든 사람과 시각 |
| 보고서 생성 | 보고서, 보고서에 넣은 증적 | 프로젝트, 제목, 상태, 파일 위치, 만든 사람과 시각 |
