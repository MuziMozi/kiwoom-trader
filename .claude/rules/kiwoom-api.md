---
paths:
  - "src/*/java/com/kiwoom/trader/client/**"
  - "src/*/java/com/kiwoom/trader/realtime/**"
  - "src/*/java/com/kiwoom/trader/order/**"
---

# 키움 API

- 필드 이름과 api-id는 공식 명세에서 확인하고 쓴다. 공식 명세를 볼 수 없어 다른 자료를 썼으면 PR에 적는다.
- HTTP 200이어도 `return_code`가 0이 아니면 실패다. 상세 코드는 `return_msg` 안에 있을 수 있다.
- 숫자는 0이 채워진 문자열로 온다. 현재가의 부호는 음수가 아니라 등락 방향이다. 값을 읽지 못하면 0으로 바꾸지 말고 실패시킨다.
- 종목코드에는 `A` 같은 앞글자나 `_AL`, `_NX`가 붙을 수 있다. `KiwoomValues`로 읽는다.
- 모든 REST 호출은 호출 제한을 거친다. 모의투자 한도는 api-id마다 초당 1회다.
- 자동 재시도는 조회에만 쓴다. 주문은 재시도하지 않고, 결과를 모르면 미체결과 체결 조회로 확인한다.
- 로그와 예외 메시지에 요청 본문, 토큰, 계좌번호를 넣지 않는다.
