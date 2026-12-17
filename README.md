# Trace MES | 사출 공정의 생산실적 추적

**설비 통신이 30분 동안 끊겼다면, 어느 시간대에 몇 개를 생산했다고 기록해야 할까요?**

가상의 커넥터 하우징 공장을 모델링한 개인 프로젝트입니다. 설비의 누적 카운터에서 생산량을 계산하고, 통신 공백으로 특정 시간대에 몰린 실적을 검토합니다. 원본은 보존하고 승인된 보정만 유효 실적에 반영합니다.

**개인 프로젝트** · 생산실적 누락과 보정 문제를 주제로 업무 흐름과 데이터 관계를 설계했습니다. Spring Boot API, React 화면과 가상 설비 시뮬레이터를 구현하고 검증하는 과정에서 AI 개발 도구인 Codex를 활용했습니다. 특히 이번 티켓 기능은 Codex로 기존 코드를 비교하고 수정한 뒤 자동화 테스트로 확인했습니다.

## 한 건의 작업지시로 보는 처리 과정

08:45부터 09:15까지의 수신 공백을 가정했습니다. 분당 2사이클, 한 사이클에 4개를 생산하는 조건에서 30분간의 증가량은 240개입니다. 마지막 수신 시각으로 집계하면 240개가 모두 09시대에 포함됩니다. 양쪽 시간대에 공백이 15분씩 걸쳐 있으므로 절반인 120개를 08시대로 옮기는 안을 제시합니다.

| 생산 시간대 | 원시 집계 | 승인된 보정 | 유효 실적 |
| --- | ---: | ---: | ---: |
| 08시 | 336 | +120 | 456 |
| 09시 | 600 | −120 | 480 |
| **합계** | **936** | **0** | **936** |

이 배분은 시간 비례 추정입니다. 공백 동안 실제로 설비가 멈췄다면 생산 시점은 달라질 수 있습니다. 그래서 작업자가 근거를 남기고 다른 관리자가 승인하도록 했습니다. 이후 양품 920개, 불량 12개, 시험편 4개로 구분하고 양품을 460개씩 두 상자에 포장합니다.

![작업지시에서 원본과 승인 보정, 유효 실적 비교](docs/order.png)

[요청자와 승인자 및 검토 근거 보기](docs/review.png) · 화면은 로컬 앱에서 생성한 합성 데이터를 읽기 전용으로 표시한 결과입니다. 미해결 3건은 비교를 위해 추가 생성한 통신 공백, 수량 급증, 카운터 초기화 사례입니다.

## MES/POP에서 가져온 현장 조사 방식

이전 수업 과제인 [C# MES/POP 시뮬레이터](https://github.com/lsjun1/mes-pop-simulator)에는 장애 검색과 해결 시각 기록이 있었습니다. Trace MES에서는 해결한 티켓도 일반 조치로 바꿀 수 있었고 목록에는 마지막 메모만 보였습니다. 이제 **데이터 검토 → 현장 조사 티켓**에서 최근 접수 100건을 상태와 검색어로 좁히고, 이력에서 작업자별 조치와 해결 시각을 확인할 수 있습니다.

해결 후 같은 문제가 생기면 재조사 사유를 기록합니다. 이전 해결 내역은 보존하고 현재 해결 시각만 비웁니다. 조사 티켓을 닫아도 생산실적과 별도 검토 항목은 바뀌지 않습니다. [처리 규칙과 검증 방법](docs/ticket-review.md)

![현장 조사 티켓의 접수, 조치, 해결, 재조사와 재해결 이력](docs/ticket-demo.png)

## 실행 검증

2026년 12월 17일에 별도 PostgreSQL 데이터베이스에서 Java 통합 테스트 26개와 Python 업무 규칙 테스트 22개를 실행해 모두 통과했습니다. TypeScript·Vite 빌드와 Maven 패키징 후 HTTP로 보정 승인, 검사, 포장, 라벨 재발행과 역추적을 확인했습니다. Chromium에서 로그인, 작업지시 상세와 데이터 검토 화면을 확인했습니다.

## 코드에서 확인하기

| 현장 문제 | 구현과 검증 |
| --- | --- |
| 재전송된 신호가 생산량을 부풀릴 수 있음 | [이벤트 처리](backend/src/main/java/dev/tracemes/MesService.java)에서 같은 이벤트의 중복 집계를 막고 내용이 달라지면 충돌 처리 |
| 설비 통신 공백과 카운터 초기화 | [시뮬레이터](backend/src/main/java/dev/tracemes/Scenario.java)에서 정상·공백·초기화·급증 재현 |
| 승인 과정에서 원본이 바뀔 위험 | [DB 스키마](backend/src/main/resources/db/migration/V1__core.sql)에서 원시 기록을 보호하고 보정을 별도 기록 |
| 작업자가 자기 요청을 승인하거나 초과 포장할 위험 | [통합 테스트](backend/src/test/java/dev/tracemes/MesIntegrationTest.java)에서 권한, 총량, 동시 처리, 포장 한도 검증 |

## 구조와 실행

React 19 · TypeScript → [Spring Boot REST API](backend/src/main/java/dev/tracemes/Api.java) → PostgreSQL 17 · Flyway

원자재 입고 → 건조 및 투입 → 작업지시 → 설비 신호 집계 → 실적 검토 → 검사·승인 → 포장 및 LOT 역추적

1. JDK 17, Maven 3.9, Node.js 22 이상, PostgreSQL 17, Python 3을 준비합니다. 로컬 PostgreSQL에 전용 사용자와 비어 있는 데모용·테스트용 DB를 각각 만듭니다.
2. PowerShell에서 `DB_URL`과 `TEST_DB_URL`을 각각 다른 PostgreSQL JDBC 주소로 설정합니다. `DB_USER`, `DB_PASSWORD`, `MACHINE_API_KEY`, `DEMO_PASSWORD`는 로컬 환경 변수로만 지정합니다. 최초 계정 생성 시 데모 비밀번호는 12자 이상이어야 합니다.
3. 저장소 루트에서 아래 명령을 실행합니다. Windows에서는 Maven과 npm이 PATH에 있어야 합니다.

```powershell
$env:TRACE_DEMO = 'true'
./scripts/build.ps1
java -jar backend/target/trace-mes-1.0.0.jar
```

[로컬 앱](http://127.0.0.1:8088)에서 manager, operator 또는 reviewer로 로그인합니다. 같은 환경 변수로 다른 터미널에서 아래 검증을 진행합니다. HTTP 시연은 데모 DB에 합성 데이터를 추가합니다.

```powershell
python -m unittest discover -s tests -p "*_test.py"
mvn -f backend/pom.xml test
python scripts/demo_walkthrough.py
```

[구현 범위와 제약](docs/implementation.md) · [설계 결정](docs/adr) · [공개 참고 자료](docs/public-research.md)

실물 PLC 및 현장 설비를 연결하지 않았으며 공정 조건과 생산량은 모두 가상입니다. 실제 도입 전에는 설비 태그 정의, 공정 조건, 장애 복구와 권한 정책을 현장에서 검증해야 합니다.



