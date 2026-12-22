# kiwoom-trader

키움 REST API와 WebSocket을 이용하는 국내 주식 자동매매 서비스입니다. OpenAPI+(Windows 전용 OCX)와 Python 매매 엔진으로 나뉘어 있던 이전 프로젝트를 Spring Boot 하나로 다시 만들고 있습니다.

> 현재 단계: M3 매매 판단. 아직 주문은 내지 않습니다. 개발은 모의투자에서만 진행합니다.

## 기술

Java 17, Spring Boot 4, JPA, MySQL 8.4, Flyway, Thymeleaf, Testcontainers

## 실행

JDK 17과 Docker Desktop이 필요합니다.

1. `.env.example`을 `.env`로 복사하고 MySQL 비밀번호 두 개를 채웁니다.
2. Docker Desktop을 켭니다.
3. `gradlew.bat bootRun`을 실행합니다. (macOS, Linux는 `./gradlew bootRun`)
4. http://localhost:8080 에 접속합니다. 아이디는 `user`, 비밀번호는 실행 로그에 출력됩니다.

### 키움 모의투자 연결 확인

`.env`에 모의투자 앱키 두 개(`KIWOOM_APP_KEY`, `KIWOOM_SECRET_KEY`)를 넣고 아래처럼 실행하면 토큰을 발급받아 잔고를 한 번 조회합니다. 로그에는 보유 종목 수만 남습니다.

```
.\gradlew.bat bootRun --args="--kiwoom.check=true"
```

### 실시간 시세 확인

종목코드를 넣고 실행하면 장중에 1분 거래금액을 로그로 보여 주고, 15시 35분이 지나면 키움 1분봉과 자동으로 비교합니다. 결과는 `logs/realtime-check-result.txt`에 남습니다. 전날 밤에 켜 두어도 되지만 PC가 절전 모드로 들어가지 않아야 합니다.

```
.\gradlew.bat bootRun --args="--kiwoom.check-realtime=005930,000660"
```

테스트는 `.\gradlew.bat build`로 실행합니다. MySQL 컨테이너는 자동으로 뜨고 사라집니다.

## AI와 일하는 방식

사람이 규칙과 방향을 정하고 Claude Code가 구현과 검증을 맡습니다. 규칙은 [CLAUDE.md](CLAUDE.md), 과정은 [docs/ai-log.md](docs/ai-log.md)에 있습니다.

## 매수 한도

한 번에 1,000,000원, 하루 합계 10,000,000원이 기본값입니다. 바꾸려면 `.env`에 `TRADING_MAX_ORDER_AMOUNT`, `TRADING_MAX_DAILY_BUY_AMOUNT`를 원 단위로 적습니다. 규칙은 [주문 명세](docs/spec/orders.md)에 있습니다.
