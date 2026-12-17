package dev.tracemes;

import static dev.tracemes.Support.*;

import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class Scenario {

  final MesService mes;
  final org.springframework.jdbc.core.JdbcTemplate db;

  @Value("${trace.demo}")
  boolean enabled;

  Scenario(MesService mes, org.springframework.jdbc.core.JdbcTemplate db) {
    this.mes = mes;
    this.db = db;
  }

  @Transactional
  public Map<String, Object> run(Actor actor, Map<String, Object> input) {
    actor.admin();
    require(enabled, 403, "DEMO_DISABLED", "시나리오 실행은 데모 환경에서만 허용됩니다.");
    String mode = optional(input, "mode", "gap");
    require(
      Set.of("normal", "gap", "reset", "spike").contains(mode),
      400,
      "MODE",
      "시나리오를 확인하세요."
    );
    String machine = optional(input, "machineId", "IM-01");
    mes.machineLock(machine);
    require(
      db.queryForObject(
        "select count(*) from work_order where machine_id=? and state in ('RUNNING','PAUSED')",
        Integer.class,
        machine
      ) == 0,
      409,
      "BUSY",
      "진행 중인 지시를 먼저 완료하세요."
    );
    String order = mes
      .createOrder(
        actor,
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
    mes.charge(actor, order, Map.of("lotId", "RESIN-001", "dryingId", "DRY-001", "qtyKg", 1));
    mes.orderAction(actor, order, "start", Map.of());
    Instant start = OffsetDateTime.parse("2026-04-20T08:03:00+09:00").toInstant();
    String session = "SCENARIO-" + id();
    mes.ingest(event(order, machine, session, 0, start, 0));
    int sent = 1;
    for (int seconds = 3; seconds < 7020; seconds += 3) {
      if (mode.equals("gap") && seconds > 2520 && seconds < 4320) continue;
      long counter = (long) Math.ceil(seconds / 30.0);
      if (mode.equals("reset") && seconds >= 3600) counter -= 120;
      if (mode.equals("spike") && seconds >= 3600) counter += 60;
      mes.ingest(event(order, machine, session, seconds, start.plusSeconds(seconds), counter));
      sent++;
    }
    mes.orderAction(actor, order, "complete", Map.of());
    mes.audit(
      actor,
      "SCENARIO_EXECUTED",
      order,
      Map.of("mode", mode, "events", sent, "origin", "SYNTHETIC")
    );
    return Map.of(
      "orderId",
      order,
      "events",
      sent,
      "mode",
      mode,
      "rawQty",
      mes.rawTotal(order),
      "buckets",
      mes.buckets(order)
    );
  }

  static Map<String, Object> event(
    String order,
    String machine,
    String session,
    long seq,
    Instant time,
    long counter
  ) {
    return Map.of(
      "eventId",
      session + ":" + seq,
      "orderId",
      order,
      "machineId",
      machine,
      "session",
      session,
      "seq",
      seq,
      "sourceTime",
      time.toString(),
      "counter",
      counter,
      "counterKind",
      "CYCLES"
    );
  }
}
