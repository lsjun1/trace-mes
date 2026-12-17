# 구현 계약과 검토 가이드
기준일: 2026-11-11. 실행 가능한 개인 프로젝트 MVP 범위를 정의한다.

## 범위와 출처
가상 품번 HSG-DEMO-001, 비밀봉 플라스틱 커넥터 하우징. 접점 프레스/도금/압착/와이어 하네스 조립은 다른 생산 도메인이므로 포함하지 않는다. TE 제품의 재질·구조, Yazaki 하우징 취급/검사, BASF 재질 가공, EUROMAP·OPC 데이터 의미, ARBURG 추적 개념을 참고했다. 원문 URL과 적용 구분은 public-research.md와 화면의 설계 근거에 있다. ProBayes는 향후 참고 후보이며 다운로드·학습·재생하지 않았다.

**데모 가정**: 4캐비티, 30초 사이클, PBT-DEMO, 건조 240분 이상/100~120°C/수분 0.04% 이하, 공백 90초, 급증 허용 ceil(경과시간/사이클)*1.5. 모두 제품 승인 조건이나 산업 표준이 아니다. 실제 수지는 특정 등급 제조사 데이터시트와 승인 레시피가 필요하다.

## 데이터 처리 계약
1. eventId 고유키 + 정렬한 JSON payload 해시. 동일 재전송은 재집계하지 않고 다른 내용이면 409. 설비·지시 행 잠금으로 같은 설비의 동시 처리를 직렬화한다.
2. 처음 받은 누적값과 세션 변경 첫값은 기준점이다. 이전 생산을 현재 지시에 더하지 않는다. CYCLES는 유효 캐비티 수를 곱하고 PARTS는 이미 개수다.
3. 리셋은 증분 0. counterMax가 명시되고 경과시간으로 설명 가능한 감소만 rollover로 계산. 순번/원천시각 역행과 단위 변경은 보존하되 집계 제외.
4. 급증은 원천의 차이를 원시 실적에 남기고 미해결 finding으로 출하를 차단한다. 이를 확정 양품으로 간주하지 않는다. 근거 기반 음수 보정 또는 검토 종료가 필요하다.
5. 원천 UTC 시간을 KST 시간대로 집계한다. 명시된 작업 ID와 동기화된 시뮬레이터 시계를 신뢰한다. 지시가 진행 중이 아니면 이벤트를 보존하고 수량 제외. 실제 지연 재전송을 과거 작업에 자동 배정하는 기능은 없다.
6. 원시 실적 + 승인 보정 = 유효 실적. 추정 배분은 최대 나머지 방식의 사이클 단위 정수 배분이고 합계 0이다. 수신 끝 시간대에 원래 귀속된 양을 빼서 delta 원장을 작성한다.
7. 요청 당시 지시 revision이 바뀌면 승인 거부. 요청자 자기 승인 금지, 종결 변경 금지, 같은 승인 재시도 멱등. 완료 후 보정 시 스냅샷 추가와 기존 검사·출하 승인 무효화.
8. 이벤트·검사·감사·보정 항목·스냅샷은 DB 트리거로 update/delete 금지. DB superuser까지 통제하는 법적 위변조 방지 인증은 아니다.

## 자재·검사·포장
지시 시작 전 합격 건조 배치와 사용 가능 재질 일치 Lot 하나를 연결한다. 투입 kg는 예약/불출 기록이며 실제 부품 중량으로 자동 역산하지 않는다. 혼합, 재분쇄, 중간 보충, 취소 투입 환입은 미지원이다. 취소한 지시의 투입 수량도 감사 목적상 그대로 차감된다.
검사는 완료 지시에 전수 수량 구분을 기록한다. 합격+불합격+시험편+보류=유효 개수. 재검사는 추가 기록이며 최신 판정을 적용한다. 이미 포장된 양보다 합격 수량을 줄일 수 없다. 미해결 finding·보류·재질 보류가 있으면 출하 승인 불가. 포장에도 자재 상태를 다시 잠금 확인한다. 포장별 ID와 재발행 이력을 기록하지만 실제 바코드 인쇄기·배송/ERP 출하 처리는 연결하지 않았다.
지시 하나를 생산 Lot 경계로 삼는다. 별도의 복수 생산 Lot 분할/병합 엔티티 대신 자재→지시→포장 관계로 역추적한다. 개체별 serial 추적이나 불량 캐비티 자동 격리는 없다.

## 기존 설계에서 구체화한 사항
- 기존 JWT/별도 ORM 구상 대신 BCrypt + 1시간 서버 세션 + Spring JDBC/Flyway. 세션 토큰 원문은 DB에 저장하지 않고 SHA256 해시를 보관한다.
- 실제 PLC 대신 명시적인 JSON 수집 계약과 서버 합성 시나리오를 구현했다. OPC UA 규격 준수 구현/인증이나 설비 제어 기능은 아니다.
- 데이터 finding과 작업 issue는 구분했다. 물리 설비 Alarm 프로토콜·실시간 스트리밍·복구 수집 에이전트는 후속 범위다.
- UI는 5초 폴링, 최신 지시/검토 목록 각 100개와 감사 80개를 조회한다. 현재 대시보드는 전체 이력 KPI가 아니다. 대규모 검색·페이지네이션·데이터 보존 정책은 후속 범위다.
- 제품/금형/설비는 seed 기준정보 조회만 제공한다. 관리자 CRUD, 레시피 버전 관리, 다공장·교대·계획 최적화는 미지원이다.
- AAS 외부 표현, OEE, SPC/Cpk, PPAP/IATF 준수 검증, 클라우드 Spring 운영 배포, CI/CD는 이번 MVP에 포함하지 않았다.

## 주요 API
모두 /api 접두사. 세션 Bearer 필요(health/login 제외). machine-events는 X-API-KEY 필요.
- auth/login, auth/logout; GET state / health / export
- POST orders; orders/{id}/actions/start|pause|resume|complete|cancel
- POST materials; materials/{id}/status; drying; orders/{id}/charges
- POST machine-events (eventId, machineId, orderId, session, seq, sourceTime, counter, counterKind; 선택 counterMax)
- GET orders/{id}/events (최근 원천시각 순 200건)
- POST orders/{id}/adjustments; adjustments/{id}/review
- POST findings/{id}; issues; issues/{id}
- POST orders/{id}/inspections; orders/{id}/release; orders/{id}/packages; packages/{id}/reprint
- GET trace?query=Lot또는지시또는포장ID
- POST demo/scenario (mode=normal|gap|reset|spike, machineId 선택)
정확한 요청 예는 scripts/demo_walkthrough.py 및 backend 테스트에 있다.

## 검토 순서
1. 설계 근거에서 원문 자료와 데모 가정 구분 확인.
2. 작업지시에서 936개 지시의 원시 336/600, 유효456/480 비교.
3. 데이터 검토에서 요청자 operator, 승인자 manager와 보정 항목 확인.
4. 검사·포장에서 양품920/불량12/시험편4/보류0, 박스460개 2건 확인.
5. RESIN-001 또는 포장 ID로 Lot 추적.
6. 로컬 시뮬레이터에서 새 공백 시나리오 실행, 작업자로 보정 요청 후 다른 관리자로 승인.
7. 잘못된 합계 검사, 초과 포장, 자기 승인, 동일 이벤트 재전송을 테스트와 대조.

## 남은 검증
2026-12-17에 PostgreSQL 연동 테스트 26개와 Python 업무 규칙 테스트 22개를 통과했다. 데스크톱 Chromium에서 로그인, 작업지시 조회, 티켓 등록·해결·검색·재조사와 이력 표시를 확인했다. [티켓 변경 규칙](ticket-review.md)에 동시 수정 검증 범위를 정리했다. 모바일 기기와 실제 공장 설비는 검증하지 않았다. 현장 도입 전에는 공정 담당자와 설비 신호의 단위, 복구 절차, 재질별 조건을 확인하고 실제 표본 데이터로 연동 시험을 해야 한다.

