# kiwoom-trader

키움 REST API로 국내 주식을 자동매매하는 Spring Boot 단일 서비스. 사용자의 PC에서만 실행한다.

## 명령

- 빌드와 전체 테스트: `./gradlew build` (Windows: `gradlew.bat build`)
- 테스트 하나만: `./gradlew test --tests "클래스이름"`
- 실행: `./gradlew bootRun` (compose.yaml의 MySQL이 함께 뜬다)
- 테스트와 실행 모두 Docker가 켜져 있어야 한다.

## 안전 규칙 (예외 없음)

- 모의투자 도메인(`mockapi.kiwoom.com`)만 사용한다. 실전 도메인으로 바꾸는 일은 사용자가 직접 결정한다.
- 이 저장소는 공개다. 앱키, 시크릿, 토큰, 계좌번호, 비밀번호를 코드, 테스트, 로그, 문서, 커밋에 남기지 않는다.
- 비밀값은 `.env`에만 두고, `.env`는 읽거나 고치지 않는다. 새 항목은 `.env.example`에 이름만 추가한다.
- 테스트에서 실제 키움 서버를 호출하지 않는다.
- 주문 접수 응답은 체결이 아니다. 매매 상태와 수량은 체결을 확인한 뒤에만 바꾼다.

## 구조

`com.kiwoom.trader` 아래에 모듈별 패키지를 둔다. 필요한 단계에서 만들고 미리 만들지 않는다.

- `client`: 키움 REST 호출, 토큰, 호출 제한
- `realtime`: WebSocket 시세 수신, 1분 거래대금 집계
- `strategy`: 매매 판단. Spring, JPA, 키움 클라이언트에 의존하지 않는 순수 Java
- `order`: 주문과 체결 추적, 한도, 긴급 정지
- `trading`: 관심종목 설정, 시세와 판단과 주문의 연결
- `web`: Thymeleaf 화면과 로그인

## 작업 방식

- 기능 하나에 브랜치 하나, PR 하나. 브랜치는 `develop`에서 만들고 PR도 `develop`으로 보낸다.
- `main`에는 단계(M0, M1, ...)가 끝날 때 `develop`에서 보내는 PR만 병합한다. `main`과 `develop`에 직접 푸시하지 않는다.
- 병합은 사용자가 한다.
- 실제 매매 수치는 저장소에 올리지 않는다. `trading-rules.properties`에만 두고, 코드와 테스트는 임의의 수치를 쓴다.
- 매매 규칙의 기준은 사용자의 기획서다. 이전 프로젝트의 코드를 근거로 삼지 않는다.
- 매매 규칙은 명세와 테스트를 먼저 쓰고 구현한다. 명세에 없는 규칙은 추측하지 말고 사용자에게 묻는다.
- 키움 API의 필드 이름과 api-id는 공식 명세에서 확인하고 쓴다.
- DB 변경은 `src/main/resources/db/migration`에 새 Flyway 파일로 추가한다. 이미 병합된 파일은 고치지 않는다.
- 금액은 정수(원)나 `BigDecimal`로 계산한다. `double`을 쓰지 않는다.
- 테스트 메서드 이름은 영어로 쓰고 한국어 설명은 `@DisplayName`에 적는다. 한글 메서드 이름은 일부 환경에서 리포트 생성을 깨뜨린다.
- 작업이 끝나면 `docs/ai-log.md`에 사람이 결정한 것, AI가 한 것, AI가 틀린 것을 사실대로 적는다.
