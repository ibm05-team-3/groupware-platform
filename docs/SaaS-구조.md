# SaaS 구조

사이트 운영자는 `platform-web` 하나를 쓴다. 고객사는 여러 개이고, 고객사마다 `tenant-web`이 있다. 화면은 서비스 상자 하나를 거치고, 그 서비스들은 데이터베이스를 같이 쓴다.

```mermaid
flowchart TB
    operator["사이트 운영자"] --> hq["platform-web"]

    subgraph customers["고객사"]
        direction TB
        c1["고객사 A"]
        c2["고객사 B"]
        c3["고객사 C"]
    end

    subgraph webs["tenant-web"]
        direction TB
        p1["slug A"]
        p2["slug B"]
        p3["slug C"]
    end

    subgraph services["서비스"]
        direction TB
        user["user-service"]
        hr["hr-service"]
        att["attendance-service"]
        pay["payroll-service"]
        appr["approval-service"]
        ai["ai-service"]
    end

    db[("데이터베이스")]

    c1 --> p1
    c2 --> p2
    c3 --> p3

    hq --> services
    p1 --> services
    p2 --> services
    p3 --> services
    services --> db
```

고객사가 더 있어도 `tenant-web`이 하나씩 늘 뿐, 서비스 상자와 데이터베이스는 그대로다.

## 데이터는 행의 회사 번호로 나눈다

테이블은 회사가 같이 쓴다. 고객사 업무 행마다 `tenant_id`가 있고, 이 값이 어느 회사 행인지 가른다.

`tenant-web`에 로그인하면 토큰의 `context`는 `tenant`이고 `tenant_id`는 그 회사 하나다. 조회와 저장은 그 번호와 같은 행만 다룬다. 주소의 `slug`는 회사를 고르는 이름이고, 고른 뒤 토큰에 들어가는 값이 `tenant_id`다. 화면이 요청에 실어 보낸 회사 번호는 쓰지 않는다.

같은 사번이라도 회사가 다르면 다른 행이다. 그래서 중복 금지는 `(tenant_id, 사번)`처럼 회사 번호와 함께 건다.

`platform-web` 토큰은 `context`가 `platform`이고 `tenant_id`가 없다. 회사 목록처럼 여러 회사를 보는 일은 이 토큰의 본사 권한으로만 연다.

```mermaid
flowchart LR
    a["slug A<br/>토큰 tenant_id = A"] --> rowA["A 행"]
    b["slug B<br/>토큰 tenant_id = B"] --> rowB["B 행"]
    c["slug C<br/>토큰 tenant_id = C"] --> rowC["C 행"]
    rowA --> db[("같은 테이블")]
    rowB --> db
    rowC --> db
```
