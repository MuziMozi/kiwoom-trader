---
paths:
  - "src/main/resources/db/migration/**"
  - "src/main/java/**/*Entity.java"
  - "src/main/java/**/*Repository.java"
---

# DB

- DB 변경은 `src/main/resources/db/migration`에 새 Flyway 파일로 추가한다. 이미 병합된 파일은 고치지 않는다.
- 파일 이름은 `V번호__영어_설명.sql`로 짓는다. 예: `V1__create_watch_stock.sql`
- JPA 엔티티 클래스 이름은 `Entity`로, 저장소 인터페이스 이름은 `Repository`로 끝낸다.
- 스키마는 Flyway만 바꾼다. `ddl-auto`는 `validate`로 둔다.
