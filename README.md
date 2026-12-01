# weet-remake — PT 클래스 주문·결제 백엔드

[![CI/CD](https://github.com/shu-rimp/weet-remake/actions/workflows/ci-cd.yml/badge.svg)](https://github.com/shu-rimp/weet-remake/actions/workflows/ci-cd.yml)

**2022년에 작성헀던 결제 코드에서 허점 8개를 찾아, 다시 설계하고 테스트로 막았습니다.**

- 체험: **https://weet.shurimp.com** 
- Kotlin · Spring Boot 4 · JPA/QueryDSL · PostgreSQL · 토스페이먼츠 · Testcontainers · GitHub Actions

> **출처**: [weet](https://github.com/weeeeeeet/weet)은 2022년 7인 팀 프로젝트(PT 매칭 플랫폼, Spring 5 + MyBatis + JSP + Oracle)입니다.
> 이 레포는 그중 **제가 맡았던 클래스·결제·쿠폰 모듈만 혼자 다시 설계한 것**입니다. 대시보드, 커뮤니티, 소셜 로그인 같은 다른 팀원의 기능은 포함하지 않습니다.

---

## 체험해 보기

1. 첫 화면에서 **체험하기**를 누르면 방문자마다 새 체험 회원이 만들어지고 바로 로그인됩니다.
2. 쿠폰을 받고 **[결제 체험] 1:1 PT 맛보기 1회 (100원)** 클래스를 주문합니다.
3. 토스 결제창에서 결제하면 서버가 승인 API를 호출해 결제를 확정합니다.
4. **내 결제 내역**에서 환불하고, 같은 클래스를 다시 결제해 볼 수 있습니다.

체험 회원은 방문자마다 따로 만듭니다. 계정 하나를 여럿이 같이 쓰면 "쿠폰은 회원당 1장", "같은 클래스는 동시에 1건만 수강"이라는 제약 때문에 서로 막히기 때문입니다.

---

## Before → After: 원본의 구멍 8개

원본 링크는 커밋 [`8d4509a`](https://github.com/weeeeeeet/weet/tree/8d4509ac7d2c8a2299b1f04f91a12b808693b0c4)로 고정했습니다.

| # | 원본 문제 | 결과 | 다시 설계한 방법 | 증명하는 테스트 |
|---|---|---|---|---|
| 1 | [실패를 `return "FAIL:02"` 문자열로 처리](https://github.com/weeeeeeet/weet/blob/8d4509ac7d2c8a2299b1f04f91a12b808693b0c4/src/main/java/com/weet/app/pay/service/PayServiceImpl.java#L57-L63) | `@Transactional`인데 예외가 없어 **반쯤 저장된 채 커밋** (결제 기록은 있는데 수강 등록은 없음) | 실패는 모두 예외로 던지고, 도메인 규칙은 엔티티의 `check()`/`require()`로 검사 | `OrderServiceIntegrationTest` › 실패하면 롤백 |
| 2 | [`ServiceException extends Exception`](https://github.com/weeeeeeet/weet/blob/8d4509ac7d2c8a2299b1f04f91a12b808693b0c4/src/main/java/com/weet/app/exception/ServiceException.java#L5) (checked) | Spring은 기본적으로 **checked 예외에 롤백하지 않음** | `BusinessException : RuntimeException` | 위와 같음 (쿠폰 선점 후 정원 마감 → 쿠폰도 되돌아감) |
| 3 | [`status == "paid"`만 보고 저장](https://github.com/weeeeeeet/weet/blob/8d4509ac7d2c8a2299b1f04f91a12b808693b0c4/src/main/java/com/weet/app/pay/controller/PayController.java#L99-L101), 금액 검증 없음 | 클라이언트가 금액을 바꾸면 100원에 수강 등록 | 금액은 서버가 DB에서 계산해 주문에 저장. 승인 요청 금액이 다르면 **토스를 부르지 않고 거부**. DB `CHECK (total = original - discount)` | `금액을 바꿔서 승인하면 400이고 토스를 부르지 않는다` |
| 4 | [`userId`를 요청 파라미터로 받음](https://github.com/weeeeeeet/weet/blob/8d4509ac7d2c8a2299b1f04f91a12b808693b0c4/src/main/java/com/weet/app/pay/controller/PayController.java#L86) | 남의 계정으로 결제·수강 등록 가능 | 회원 id는 항상 세션(`@AuthenticationPrincipal`)에서 꺼냄. 남의 주문은 404 | `주문은 본문에 memberId를 넣어도 무시하고 로그인한 회원으로 만든다`, `남의 주문을 승인하려 하면 404이고 토스를 부르지 않는다` |
| 5 | [쿠폰 사용 UPDATE에 미사용 조건 없음](https://github.com/weeeeeeet/weet/blob/8d4509ac7d2c8a2299b1f04f91a12b808693b0c4/src/main/resources/com/weet/app/pay/mapper/CouponMapper.xml#L57-L65) | 쓴 쿠폰을 계속 재사용 | 쿠폰 상태 `UNUSED → RESERVED(주문) → USED(결제)`, 행 락 + 부분 유니크 인덱스(진행 중·결제된 주문 하나에만 걸림) | `같은 쿠폰으로 서로 다른 클래스를 동시에 주문하면 하나만 성공한다` |
| 6 | [정원 확인 없이 수강생 INSERT](https://github.com/weeeeeeet/weet/blob/8d4509ac7d2c8a2299b1f04f91a12b808693b0c4/src/main/resources/com/weet/app/pay/mapper/PayMapper.xml#L43-L56) | 정원 초과 판매 | 주문할 때 클래스 행을 `SELECT … FOR UPDATE`로 잠그고 자리 선점. DB `CHECK (reserved_count BETWEEN 0 AND capacity)`가 최후 방어 | `정원 10명에 20명이 동시에 주문하면 정확히 10명만 성공한다` |
| 7 | [검증 흐름 전체에 중복 요청 방어 없음](https://github.com/weeeeeeet/weet/blob/8d4509ac7d2c8a2299b1f04f91a12b808693b0c4/src/main/java/com/weet/app/pay/controller/PayController.java#L82-L117) | 요청이 두 번 오면 결제·등록이 두 번 저장 | 주문 행 락 + 상태 전이(`PENDING`일 때만 승인 시작). `payment(order_id)`, `payment(payment_key)` 유니크 | `이미 결제된 주문을 다시 승인하면 토스를 다시 부르지 않는다`, `취소와 승인이 동시에 와도 결제 완료나 취소 중 하나로만 끝난다` |
| 8 | [환불 API가 `return null`](https://github.com/weeeeeeet/weet/blob/8d4509ac7d2c8a2299b1f04f91a12b808693b0c4/src/main/java/com/weet/app/pay/controller/PayController.java#L129-L135) | 환불 미구현 | 승인과 같은 3단계 구조로 토스 취소 API 호출 → 주문 `REFUNDED`, 예약 취소, 자리 반환, 쿠폰 복구 | `RefundIntegrationTest` |

---

## 결제 승인 흐름

토스페이먼츠는 결제창 인증이 끝나도 **서버가 승인 API를 불러야 결제가 끝나는 구조**입니다. 그래서 금액·소유자 검증에 실패하면 승인을 부르지 않으면 됩니다. 원본(아임포트)은 결제가 끝난 뒤 서버가 사후 검증하는 구조라, 검증에 실패하면 이미 나간 돈을 취소해야 했습니다.

승인은 트랜잭션을 셋으로 나눕니다. 토스 응답을 기다리는 동안(최대 30초) DB 락과 커넥션을 잡고 있지 않기 위해서입니다.

```mermaid
sequenceDiagram
    autonumber
    participant B as 브라우저
    participant S as 서버
    participant DB as PostgreSQL
    participant T as 토스페이먼츠

    B->>S: POST /api/orders {ptClassId, memberCouponId}
    S->>DB: 클래스·쿠폰 행 잠금, 자리·쿠폰 선점, 금액 계산 → PENDING
    S-->>B: orderNo, amount
    B->>T: 결제창 (orderId=orderNo, amount)
    T-->>B: successUrl?paymentKey&orderId&amount (아직 돈이 나가지 않음)
    B->>S: POST /api/payments/confirm

    rect rgba(127,127,127,0.12)
    Note over S,DB: 1단계 tx
    S->>DB: 주문 행 잠금 → 본인 주문? 금액 일치? PENDING이고 기한 전?
    S->>DB: CONFIRMING 커밋 (실패하면 토스를 부르지 않고 거부)
    end

    S->>T: 2단계: 승인 API (트랜잭션 밖)

    rect rgba(127,127,127,0.12)
    Note over S,DB: 3단계 tx
    alt 승인 성공
        S->>DB: 결제·예약 저장, 쿠폰 USED → PAID
    else 승인 거절
        S->>DB: 자리·쿠폰 반납 → FAILED
    else 응답 없음·타임아웃
        Note over S: CONFIRMING 그대로 두고 202 응답 → 복구 스케줄러가 마무리
    end
    end
```

### 주문 상태

```
PENDING ──승인 시작──▶ CONFIRMING ──승인 성공──▶ PAID ──환불 시작──▶ REFUNDING ──취소 성공──▶ REFUNDED
   │                      │                                        │
   │                      ├──승인 거절──▶ FAILED                    └──취소 거절──▶ PAID (되돌림)
   │                      └──결과 모름──▶ (복구 스케줄러가 토스에 조회해서 확정)
   ├──결제창 닫음(취소)──▶ FAILED
   └──15분 경과──▶ EXPIRED
```

`FAILED`·`EXPIRED`가 되면 자리와 쿠폰을 바로 반납합니다.

---

## 장애 상황을 어떻게 다루나

| 상황 | 처리 |
|---|---|
| 승인 API가 타임아웃 (승인됐는지 모름) | 주문을 `CONFIRMING`으로 두고 202를 응답합니다. **복구 스케줄러**(1분 주기)가 2분 넘게 멈춘 주문을 토스에 orderId로 조회해서 `DONE`이면 결제 완료, `ABORTED`/`EXPIRED`/`CANCELED`/결제 없음이면 실패로 확정합니다. `IN_PROGRESS`처럼 아직 바뀔 수 있는 상태는 건드리지 않고 다음 주기를 기다립니다 |
| 토스는 승인했는데 우리 DB 저장이 실패 | 500 대신 `CONFIRMING`을 응답하고, 복구 스케줄러가 토스 조회 결과로 다시 저장합니다 |
| 원래 요청과 복구 스케줄러가 경쟁 | 3단계 tx는 주문 행을 잠근 뒤 `CONFIRMING`인지 다시 확인하므로 한쪽만 반영됩니다 |
| 환불 API가 타임아웃 | `REFUNDING`으로 두고 복구 스케줄러가 조회합니다. `CANCELED`면 환불을 마무리하고, `DONE`이면 취소되지 않은 것이므로 `PAID`로 되돌립니다 |
| 토스 조회 결과의 금액이나 주문번호가 다름 | 예외를 던지고 그대로 둡니다 (사람이 확인할 대상) |
| 결제창만 열고 떠남 | 15분 뒤 **만료 스케줄러**가 `EXPIRED`로 바꾸고 자리·쿠폰을 반납합니다. 결제창을 닫으면 바로 취소 API를 불러 기다리지 않고 반납합니다 |
| 결제창 인증 직후 주문이 만료됨 | 1단계에서 걸러지고 승인을 부르지 않으므로 돈이 나가지 않습니다 |

### 정합성을 지키는 장치

- **락 순서 고정**: 클래스 → 쿠폰 → 주문 → 예약. 주문·승인·환불·만료·복구 모두 같은 순서로 잠가서 데드락을 피합니다.
- **DB 제약을 최후 방어선으로**: 애플리케이션 검증이 뚫려도 DB가 막습니다.
  - `CHECK (reserved_count BETWEEN 0 AND capacity)` — 정원 초과
  - `CHECK (total_amount = original_amount - discount_amount)` — 금액 불일치
  - `UNIQUE (member_id, coupon_id)` — 같은 쿠폰 중복 발급
  - 부분 유니크 인덱스 `orders(member_coupon_id) WHERE state IN (진행 중, 결제됨)` — 쿠폰 하나는 주문 하나에만
  - 부분 유니크 인덱스 `orders(member_id, pt_class_id) WHERE state IN ('PENDING', 'CONFIRMING')` — 같은 클래스 동시 주문
  - 부분 유니크 인덱스 `reservation(member_id, pt_class_id) WHERE state = 'ACTIVE'` — 중복 수강은 막고 환불 뒤 재수강은 허용
  - `UNIQUE (order_id)`, `UNIQUE (payment_key)` — 결제 중복 저장
- **주문번호**: `261201-7KQ3M9XA`(주문일 + 헷갈리는 글자 I·L·O·U를 뺀 무작위 8자리). 순번이 아니라 다른 사람의 주문번호를 추측할 수 없습니다.

### 환불 정책

전액 환불만 지원합니다. 횟수제는 한 번도 수업을 듣지 않았을 때, 기간제는 시작일 전일 때만 환불할 수 있습니다. 환불하면 쓴 쿠폰을 돌려줍니다.

---

## API

| 메서드 | 경로 | 인증 | 설명 |
|---|---|---|---|
| POST | `/api/auth/signup` · `/login` · `/logout` | - | 회원가입, 세션 로그인, 로그아웃 |
| POST | `/api/auth/demo` | - | 체험 회원 생성 + 로그인 |
| GET | `/api/auth/me` | ✅ | 내 정보 |
| GET | `/api/classes?type=&recruitingOnly=&page=&size=` | - | 클래스 검색 (QueryDSL 동적 조건 + 페이징) |
| GET | `/api/classes/{id}` | - | 클래스 상세 (트레이너 소개 포함) |
| GET | `/api/coupons` | ✅ | 받을 수 있는 쿠폰 목록 (받음 여부 표시) |
| POST | `/api/coupons/{couponId}/issue` | ✅ | 쿠폰 발급 (회원당 1장) |
| GET | `/api/me/coupons?ptClassId=` | ✅ | 내 쿠폰함. 클래스를 주면 예상 할인 금액을 서버가 계산 |
| POST | `/api/orders` | ✅ | 주문 생성 (자리·쿠폰 선점, 금액 계산) |
| POST | `/api/orders/{orderNo}/cancel` | ✅ | 결제창을 닫았을 때 대기 주문 취소 |
| POST | `/api/payments/confirm` | ✅ | 결제 승인. 결과를 모르면 202 `CONFIRMING` |
| POST | `/api/orders/{orderNo}/refund` | ✅ | 환불. 결과를 모르면 202 `REFUNDING` |
| GET | `/api/me/orders` | ✅ | 내 결제 내역 |

에러는 모두 `{ "code", "message" }` 형태입니다. 토스가 거절하면 토스의 에러 코드(예: `REJECT_CARD_COMPANY`)를 그대로 넘깁니다.

**인증**: 화면과 API가 같은 도메인이라 쿠키 세션을 씁니다. 로그인할 때 세션 id를 바꿔 세션 고정 공격을 막습니다. CSRF 토큰 대신 `SameSite=Lax` 쿠키와 JSON 본문만 받는 API로 막습니다 (근거는 `SecurityConfig` 주석).

---

## 테스트

`@Test` 280개. push할 때마다 GitHub Actions에서 전부 실행하고, 통과해야 배포합니다.

| 종류 | 대상 | 방식 |
|---|---|---|
| 도메인 단위 테스트 | 주문·쿠폰·결제·예약 엔티티의 상태 전이와 금액 계산 | 순수 Kotlin, JUnit5 `@Nested` |
| 통합 테스트 | 주문, 승인, 환불, 만료, 복구, 쿠폰 발급 | **Testcontainers PostgreSQL** (동시성은 H2가 아니라 실제 DB에서 확인) |
| 동시성 테스트 | 정원 10명에 20명 동시 주문, 같은 쿠폰 동시 주문, 쿠폰 동시 발급, 취소·승인 경쟁 | 스레드 여러 개를 `CountDownLatch`로 동시에 출발 |
| 웹 API 테스트 | 인증, 체험하기, 주문 → 승인 → 내역 → 환불 전체 흐름 | MockMvc + 세션 |
| 쿼리 테스트 | QueryDSL 검색 조건, 페이징, count 쿼리 생략 | Testcontainers |

토스 API는 `TossPaymentsClient` 인터페이스 뒤에 두고, 테스트에서는 `FakeTossPaymentsClient`로 성공·거절·타임아웃·조회 결과를 마음대로 만듭니다.

```bash
./gradlew test   # Docker가 켜져 있어야 합니다 (Testcontainers)
```

---

## 배포

```
브라우저 ─HTTPS─▶ Cloudflare ─HTTPS(Origin 인증서)─▶ nginx ─▶ app (127.0.0.1:18080) ─▶ PostgreSQL 17
                                                   └──────────── docker compose ────────────┘
```

- VM 1대에서 docker compose로 앱과 PostgreSQL을 띄웁니다. 앱 포트는 127.0.0.1에만 묶고 DB 포트는 열지 않습니다.
- `main`에 push하면 GitHub Actions가 테스트 → SSH로 `deploy/deploy.sh` 실행. 스크립트는 새 이미지로 교체한 뒤 `/api/classes`가 응답할 때까지 기다리고, 120초 안에 뜨지 않으면 로그를 남기고 배포를 실패로 끝냅니다.
- 비밀 값(DB 비밀번호, 토스 키)은 서버의 `deploy/.env`와 GitHub Secrets에만 둡니다.

---

## 로컬 실행

```bash
# 토스페이먼츠 개발자센터의 테스트 키 (API 개별 연동 키)
export TOSS_SECRET_KEY=test_sk_...
export TOSS_CLIENT_KEY=test_ck_...

./gradlew bootRun   # 루트 compose.yaml의 PostgreSQL을 Spring Boot가 자동으로 띄움
```

http://localhost:8080 에서 화면을 볼 수 있습니다. 스키마와 시드 데이터는 Flyway(`V1__init.sql` ~ `V3__seed_trial_class.sql`)가 넣습니다.

---

## 기술 스택

| 항목 | 선택 | 이유 |
|---|---|---|
| 언어 | Kotlin 2.4 (JVM 21) | |
| 프레임워크 | Spring Boot 4.2 | Hibernate 7, Jackson 3 |
| ORM | Spring Data JPA + QueryDSL ([OpenFeign fork](https://github.com/OpenFeign/querydsl) 7.7, KSP) | 원조 QueryDSL 5.1은 Hibernate 7을 지원하지 않음 |
| DB | PostgreSQL 17 + Flyway | 부분 유니크 인덱스로 "환불 뒤 재수강"을 DB 제약으로 표현 |
| 인증 | Spring Security 세션 | |
| 결제 | 토스페이먼츠 결제창 (API 개별 연동, 테스트 키) | 서버 승인 구조라 승인 전에 검증할 수 있음 |
| 테스트 | JUnit5, Testcontainers, MockMvc | |
| 화면 | 정적 HTML + 바닐라 JS | Spring이 `static/`을 그대로 서빙. 같은 도메인이라 CORS 불필요 |
| 배포 | docker compose, nginx, Cloudflare, GitHub Actions | |

## 패키지 구조

```
com.shurimp.weet_remake
├── domain       엔티티와 상태 전이 규칙 (Orders, PtClass, MemberCoupon, Payment, Reservation …)
├── repository   Spring Data JPA, 비관적 락 조회, QueryDSL 검색
├── service      주문 생성·취소, 만료 스케줄러, 쿠폰, 조회
├── payment      토스 클라이언트, 승인·환불 3단계, 복구 스케줄러
├── web          컨트롤러, 공통 예외 처리
├── auth         회원가입, 체험 회원, UserDetails
└── config       Security, QueryDSL, Clock, 스케줄링
```

---

## 알려진 한계

- **승인 API에 `Idempotency-Key` 헤더를 보내지 않습니다.** 중복 승인은 주문 행 락과 상태 전이로 막고 있지만, 토스 쪽 멱등성까지 쓰면 한 겹 더 안전해집니다.
- **웹훅을 받지 않습니다.** 서버가 직접 승인하는 카드 결제만 다루므로 필수는 아니지만, 가상계좌를 넣으려면 필요합니다.
- **정원 동시성은 비관적 락 하나만 썼습니다.** 조건부 UPDATE, 낙관적 락과 처리량을 비교하지는 않았습니다.
- **스케줄러는 서버 1대를 가정합니다.** 여러 대로 늘리면 같은 주문을 중복 조회할 수 있습니다 (반영은 행 락 때문에 한 번만 됩니다). 그때는 분산 락(ShedLock 등)이 필요합니다.
- 복구 스케줄러가 사람이 확인할 대상(금액 불일치 등)을 남겨도 알림은 로그뿐입니다.
- 부분 환불, 트레이너의 클래스 등록·수정은 범위 밖입니다. 트레이너와 클래스는 Flyway 시드로 넣었습니다.
- 체험 회원은 정리하지 않고 쌓입니다.
