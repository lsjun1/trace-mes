package dev.tracemes;

import static dev.tracemes.Support.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@org.springframework.test.context.TestExecutionListeners(
  listeners = org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class,
  mergeMode = org.springframework.test.context.TestExecutionListeners.MergeMode.REPLACE_DEFAULTS
)
@SpringBootTest(
  properties = {
    "spring.datasource.url=${TEST_DB_URL:jdbc:postgresql://127.0.0.1:55432/trace_mes_test}",
    "spring.datasource.username=${DB_USER:trace}",
    "spring.datasource.hikari.maximum-pool-size=4",
    "trace.demo=true",
    "trace.demo-password=${DEMO_PASSWORD}",
    "trace.api-key=${random.uuid}",
  }
)
@AutoConfigureMockMvc
class MesIntegrationTest {

  @org.springframework.beans.factory.annotation.Value("${DEMO_PASSWORD}")
  String testPassword;

  @Autowired
  MesService mes;

  @Autowired
  Scenario scenario;

  @Autowired
  JdbcTemplate db;

  @Autowired
  MockMvc http;

  final Actor admin = new Actor("manager", "관리자", "ADMIN"),
    operator = new Actor("operator", "작업자", "OPERATOR"),
    reviewer = new Actor("reviewer", "검토자", "ADMIN");
  final Instant t = Instant.parse("2026-04-19T23:03:00Z");
  String machine, order, lot, dry, session;

  String newTicket() {
    return mes
      .issue(operator, Map.of("orderId", order, "title", "통신 상태 확인"))
      .get("id")
      .toString();
  }

  Map<String, Object> ticket(String id) {
    return mes
      .recentIssues()
      .stream()
      .filter(r -> id.equals(r.get("id")))
      .findFirst()
      .orElseThrow();
  }

  @Test
  void resolvedTicketKeepsHistoryOnReopen() {
    String id = newTicket();
    assertNull(ticket(id).get("resolved_at"));
    mes.issueAction(
      operator,
      id,
      Map.of("state", "IN_PROGRESS", "note", "설비 확인", "expectedRevision", 0)
    );
    mes.issueAction(
      admin,
      id,
      Map.of("state", "RESOLVED", "note", "통신 정상", "expectedRevision", 1)
    );
    var closed = ticket(id);
    assertNotNull(closed.get("resolved_at"));
    assertCode("TICKET_STATE", () ->
      mes.issueAction(admin, id, Map.of("state", "RESOLVED", "note", "덮어쓰기"))
    );
    assertCode("TICKET_STATE", () ->
      mes.issueAction(operator, id, Map.of("state", "IN_PROGRESS", "note", "변경"))
    );
    assertEquals(closed.get("resolved_at"), ticket(id).get("resolved_at"));
    mes.issueAction(operator, id, Map.of("state", "REOPEN", "note", "재발", "expectedRevision", 2));
    var reopened = ticket(id);
    assertNull(reopened.get("resolved_at"));
    assertEquals("IN_PROGRESS", reopened.get("state"));
    var events = (List<?>) reopened.get("history");
    assertEquals(4, events.size());
    assertTrue(events.stream().anyMatch(e -> "통신 정상".equals(((Map<?, ?>) e).get("note"))));
    assertTrue(
      events.stream().anyMatch(e -> "ISSUE_REOPENED".equals(((Map<?, ?>) e).get("action")))
    );
  }

  @Test
  void staleTicketUpdateDoesNotReplaceLatestNote() {
    String id = newTicket();
    mes.issueAction(
      operator,
      id,
      Map.of("state", "IN_PROGRESS", "note", "선행 확인", "expectedRevision", 0)
    );
    assertCode("STALE_TICKET", () ->
      mes.issueAction(
        admin,
        id,
        Map.of("state", "RESOLVED", "note", "늦은 입력", "expectedRevision", 0)
      )
    );
    assertEquals("선행 확인", ticket(id).get("action_note"));
    assertEquals(2, ((List<?>) ticket(id).get("history")).size());
  }

  @Test
  void reopeningNeedsResolutionAndReason() {
    String id = newTicket();
    assertCode("TICKET_STATE", () ->
      mes.issueAction(operator, id, Map.of("state", "REOPEN", "note", "미해결"))
    );
    mes.issueAction(admin, id, Map.of("state", "RESOLVED", "note", "복구"));
    assertCode("REQUIRED", () ->
      mes.issueAction(operator, id, Map.of("state", "REOPEN", "note", "  "))
    );
    assertEquals("RESOLVED", ticket(id).get("state"));
  }

  @BeforeEach
  void setup() {
    machine = "TEST-" + id();
    lot = "LOT-" + id();
    dry = "DRY-" + id();
    session = id();
    db.update("insert into machine(id,name) values(?,?)", machine, "테스트 설비");
    db.update("insert into material_lot values(?,'PBT-DEMO',?,100,0,'AVAILABLE')", lot, lot);
    db.update(
      "insert into drying_batch values(?,?,240,110,0.03,'PASS','operator',current_timestamp)",
      dry,
      lot
    );
    order = mes
      .createOrder(
        admin,
        Map.of(
          "machineId",
          machine,
          "productId",
          "HSG-DEMO-001",
          "moldId",
          "MOLD-04",
          "planQty",
          1000,
          "cavities",
          4,
          "cycleSec",
          30
        )
      )
      .get("id")
      .toString();
  }

  void start() {
    mes.charge(operator, order, Map.of("lotId", lot, "dryingId", dry, "qtyKg", 1));
    mes.orderAction(operator, order, "start", Map.of());
  }

  Map<String, Object> ev(long seq, long counter, int sec) {
    return Scenario.event(order, machine, session, seq, t.plusSeconds(sec), counter);
  }

  void produce() {
    start();
    mes.ingest(ev(0, 0, 0));
    mes.ingest(ev(1, 10, 300));
  }

  String request(Actor actor, long delta) {
    return mes
      .requestAdjustment(
        actor,
        order,
        Map.of(
          "reason",
          "수량 대조",
          "evidence",
          "테스트 원시 기록",
          "entries",
          List.of(Map.of("bucket", bucket(t), "delta", delta))
        )
      )
      .get("id")
      .toString();
  }

  void assertCode(String code, Runnable r) {
    ApiError e = assertThrows(ApiError.class, r::run);
    assertEquals(code, e.code);
  }

  @Test
  void authenticationAndRoleBoundary() throws Exception {
    http.perform(get("/api/state")).andExpect(status().isUnauthorized());
    http
      .perform(
        post("/api/auth/login")
          .contentType("application/json")
          .content("{\"username\":\"manager\",\"password\":\"wrong\"}")
      )
      .andExpect(status().isUnauthorized());
    var body = http
      .perform(
        post("/api/auth/login")
          .contentType("application/json")
          .content(
            new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
              Map.of("username", "operator", "password", testPassword)
            )
          )
      )
      .andExpect(status().isOk())
      .andReturn()
      .getResponse()
      .getContentAsString();
    String token = obj(body).get("token").toString();
    http
      .perform(
        post("/api/orders")
          .header("Authorization", "Bearer " + token)
          .contentType("application/json")
          .content("{}")
      )
      .andExpect(status().isForbidden());
    http
      .perform(post("/api/machine-events").contentType("application/json").content("{}"))
      .andExpect(status().isUnauthorized());
    http
      .perform(
        post("/api/auth/logout")
          .header("Authorization", "Bearer " + token)
          .contentType("application/json")
          .content("{}")
      )
      .andExpect(status().isOk());
    http
      .perform(get("/api/state").header("Authorization", "Bearer " + token))
      .andExpect(status().isUnauthorized());
  }

  @Test
  void requiresMaterialAndPassedDrying() {
    assertCode("MATERIAL_REQUIRED", () -> mes.orderAction(operator, order, "start", Map.of()));
    db.update("update material_lot set status='HOLD' where id=?", lot);
    assertCode("LOT_BLOCKED", () ->
      mes.charge(operator, order, Map.of("lotId", lot, "dryingId", dry, "qtyKg", 1))
    );
  }

  @Test
  void materialCannotOverconsume() {
    assertCode("STOCK", () ->
      mes.charge(operator, order, Map.of("lotId", lot, "dryingId", dry, "qtyKg", 101))
    );
  }

  @Test
  void materialGradeMustMatch() {
    db.update("update material_lot set grade='OTHER' where id=?", lot);
    assertCode("GRADE", () ->
      mes.charge(operator, order, Map.of("lotId", lot, "dryingId", dry, "qtyKg", 1))
    );
  }

  @Test
  void failingDryingCannotBeCharged() {
    var d = mes.dry(
      operator,
      Map.of("lotId", lot, "minutes", 30, "temperature", 110, "moisture", 0.2)
    );
    assertEquals("FAIL", d.get("status"));
    assertCode("DRYING", () ->
      mes.charge(operator, order, Map.of("lotId", lot, "dryingId", d.get("id"), "qtyKg", 1))
    );
  }

  @Test
  void baselineIsNotProductionAndDuplicatesAreIdempotent() {
    start();
    mes.ingest(ev(0, 100, 0));
    assertEquals(0, mes.total(order));
    mes.ingest(ev(1, 103, 90));
    assertEquals(12, mes.total(order));
    assertEquals(true, mes.ingest(ev(1, 103, 90)).get("duplicated"));
    assertEquals(12, mes.total(order));
    assertCode("EVENT_CONFLICT", () -> mes.ingest(ev(1, 104, 90)));
  }

  @Test
  void partCounterIsNotMultipliedByCavity() {
    start();
    var e = new HashMap<>(ev(0, 100, 0));
    e.put("counterKind", "PARTS");
    mes.ingest(e);
    e = new HashMap<>(ev(1, 112, 90));
    e.put("counterKind", "PARTS");
    mes.ingest(e);
    assertEquals(12, mes.total(order));
  }

  @Test
  void resetDoesNotCreateProduction() {
    start();
    mes.ingest(ev(0, 1240, 0));
    var r = mes.ingest(ev(1, 12, 30));
    assertEquals("COUNTER_RESET", r.get("finding"));
    assertEquals(0, mes.total(order));
    mes.ingest(ev(2, 13, 60));
    assertEquals(4, mes.total(order));
  }

  @Test
  void rolloverMustFitElapsedTime() {
    start();
    mes.ingest(ev(0, 9999998, 0));
    var e = new HashMap<>(ev(1, 2, 120));
    e.put("counterMax", 9999999);
    mes.ingest(e);
    assertEquals(16, mes.total(order));
  }

  @Test
  void sourceSequenceAndClockAreMonotonic() {
    start();
    mes.ingest(ev(0, 0, 0));
    mes.ingest(ev(2, 2, 60));
    assertEquals("OUT_OF_ORDER", mes.ingest(ev(1, 1, 30)).get("finding"));
    assertEquals(8, mes.total(order));
  }

  @Test
  void changedSessionEstablishesNewBaseline() {
    produce();
    session = id();
    assertEquals("SESSION_CHANGED", mes.ingest(ev(0, 10000, 600)).get("finding"));
    assertEquals(40, mes.total(order));
    mes.ingest(ev(1, 10001, 630));
    assertEquals(44, mes.total(order));
  }

  @Test
  void kindChangesAreQuarantined() {
    produce();
    var e = new HashMap<>(ev(2, 44, 330));
    e.put("counterKind", "PARTS");
    assertEquals("QUARANTINED", mes.ingest(e).get("disposition"));
    assertEquals(40, mes.total(order));
  }

  @Test
  void completionPreventsLaterAttribution() {
    produce();
    mes.orderAction(operator, order, "complete", Map.of());
    assertEquals("NOT_RUNNING", mes.ingest(ev(2, 11, 330)).get("disposition"));
    assertEquals(40, mes.total(order));
  }

  @Test
  void approvalSeparatesActorsAndPreservesRaw() {
    produce();
    String a = request(operator, 8);
    assertCode("SELF_APPROVAL", () ->
      mes.review(
        new Actor("operator", "op", "ADMIN"),
        a,
        Map.of("action", "approve", "note", "test")
      )
    );
    mes.review(admin, a, Map.of("action", "approve", "note", "확인"));
    assertEquals(40, mes.rawTotal(order));
    assertEquals(48, mes.total(order));
    mes.review(admin, a, Map.of("action", "approve", "note", "재시도"));
    assertEquals(48, mes.total(order));
    assertCode("TERMINAL", () -> mes.review(admin, a, Map.of("action", "reject", "note", "변경")));
  }

  @Test
  void staleApprovalRejected() {
    produce();
    String a = request(operator, 4);
    mes.ingest(ev(2, 11, 330));
    assertCode("STALE_REVISION", () ->
      mes.review(admin, a, Map.of("action", "approve", "note", "확인"))
    );
  }

  @Test
  void estimatedAllocationConservesTotal() {
    produce();
    assertCode("CONSERVATION", () ->
      mes.requestAdjustment(
        operator,
        order,
        Map.of(
          "reason",
          "test",
          "evidence",
          "test",
          "estimated",
          true,
          "entries",
          List.of(Map.of("bucket", bucket(t), "delta", 4))
        )
      )
    );
  }

  @Test
  void allocationSpansMultipleHoursAndRounds() {
    var a = MesService.allocation(
      Instant.parse("2026-04-19T23:45:00Z"),
      Instant.parse("2026-04-20T01:15:00Z"),
      180,
      4
    );
    assertEquals(120L, a.get("2026-04-20T08:00+09:00"));
    assertEquals(480L, a.get("2026-04-20T09:00+09:00"));
    assertEquals(-600L, a.get("2026-04-20T10:00+09:00"));
    assertEquals(0, a.values().stream().mapToLong(Long::longValue).sum());
    var r = MesService.allocation(t.plusSeconds(3360), t.plusSeconds(7080), 61, 4);
    assertEquals(0, r.values().stream().mapToLong(Long::longValue).sum());
  }

  @Test
  void rawEvidenceCannotBeUpdatedAtDatabase() {
    produce();
    assertThrows(org.springframework.dao.DataAccessException.class, () ->
      db.update("update machine_event set pieces=999 where order_id=?", order)
    );
    assertEquals(40, mes.rawTotal(order));
  }

  @Test
  void inspectionCountsAndReleaseGuard() {
    produce();
    mes.orderAction(operator, order, "complete", Map.of());
    assertCode("QUANTITY", () ->
      mes.inspect(
        operator,
        order,
        Map.of("goodQty", 41, "badQty", 0, "sampleQty", 0, "holdQty", 0, "note", "test")
      )
    );
    mes.inspect(
      operator,
      order,
      Map.of("goodQty", 30, "badQty", 5, "sampleQty", 0, "holdQty", 5, "note", "전수 검사")
    );
    assertCode("HOLD", () -> mes.release(admin, order));
    assertCode("NOT_RELEASED", () -> mes.pack(operator, order, Map.of("qty", 1)));
  }

  @Test
  void packagingAndGenealogy() {
    produce();
    mes.orderAction(operator, order, "complete", Map.of());
    for (var f : db.queryForList("select id from data_finding where order_id=?", order))
      mes.resolveFinding(
        admin,
        f.get("id").toString(),
        Map.of("state", "RESOLVED", "reason", "테스트 정상 공백 확인")
      );
    mes.inspect(
      operator,
      order,
      Map.of("goodQty", 35, "badQty", 4, "sampleQty", 1, "holdQty", 0, "note", "전수 검사")
    );
    mes.release(admin, order);
    String p = mes.pack(operator, order, Map.of("qty", 35)).get("id").toString();
    assertCode("OVER_PACK", () -> mes.pack(operator, order, Map.of("qty", 1)));
    assertEquals(1, ((List<?>) mes.trace(p).get("orders")).size());
    assertEquals(1, ((List<?>) mes.trace(lot).get("orders")).size());
    mes.reprint(operator, p, Map.of("reason", "손상"));
    assertEquals(
      2,
      db.queryForObject("select count(*) from label_history where package_id=?", Integer.class, p)
    );
  }

  @Test
  void concurrentEventsCountOnce() throws Exception {
    start();
    mes.ingest(ev(0, 0, 0));
    var pool = Executors.newFixedThreadPool(2);
    try {
      var a = pool.submit(() -> mes.ingest(ev(1, 1, 30)));
      var b = pool.submit(() -> mes.ingest(ev(1, 1, 30)));
      a.get(10, TimeUnit.SECONDS);
      b.get(10, TimeUnit.SECONDS);
      assertEquals(4, mes.total(order));
      assertEquals(
        2,
        db.queryForObject(
          "select count(*) from machine_event where order_id=?",
          Integer.class,
          order
        )
      );
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void concurrentStartOnlyOneOrderWins() throws Exception {
    mes.charge(operator, order, Map.of("lotId", lot, "dryingId", dry, "qtyKg", 1));
    String second = mes
      .createOrder(
        admin,
        Map.of(
          "machineId",
          machine,
          "productId",
          "HSG-DEMO-001",
          "moldId",
          "MOLD-04",
          "planQty",
          100,
          "cavities",
          4,
          "cycleSec",
          30
        )
      )
      .get("id")
      .toString();
    mes.charge(operator, second, Map.of("lotId", lot, "dryingId", dry, "qtyKg", 1));
    var pool = Executors.newFixedThreadPool(2);
    try {
      var futures = pool.invokeAll(
        List.of(
          () -> {
            try {
              mes.orderAction(operator, order, "start", Map.of());
              return true;
            } catch (ApiError e) {
              return false;
            }
          },
          () -> {
            try {
              mes.orderAction(operator, second, "start", Map.of());
              return true;
            } catch (ApiError e) {
              return false;
            }
          }
        )
      );
      long won = 0;
      for (var f : futures) if (Boolean.TRUE.equals(f.get())) won++;
      assertEquals(1, won);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void referenceScenarioAndApprovedReallocation() {
    var run = scenario.run(admin, Map.of("mode", "gap", "machineId", machine));
    String o = run.get("orderId").toString();
    assertEquals(936, mes.total(o));
    var bs = mes.buckets(o);
    assertEquals(336, n(bs.get(0).get("raw_qty")));
    assertEquals(600, n(bs.get(1).get("raw_qty")));
    var f = mes.one("select * from data_finding where order_id=? and code='DATA_GAP'", o);
    var detail = obj(f.get("details").toString());
    @SuppressWarnings("unchecked")
    var candidate = (Map<String, Object>) detail.get("candidate");
    var entries = candidate
      .entrySet()
      .stream()
      .map(e -> Map.of("bucket", e.getKey(), "delta", e.getValue()))
      .toList();
    String a = mes
      .requestAdjustment(
        operator,
        o,
        Map.of(
          "reason",
          "통신 공백",
          "evidence",
          "기준 시나리오",
          "estimated",
          true,
          "findingId",
          f.get("id"),
          "entries",
          entries
        )
      )
      .get("id")
      .toString();
    mes.review(admin, a, Map.of("action", "approve", "note", "확인"));
    bs = mes.buckets(o);
    assertEquals(456, n(bs.get(0).get("effective_qty")));
    assertEquals(480, n(bs.get(1).get("effective_qty")));
    assertEquals(936, mes.rawTotal(o));
    assertEquals(
      2,
      db.queryForObject("select count(*) from order_snapshot where order_id=?", Integer.class, o)
    );
  }
}
