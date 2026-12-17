package dev.tracemes;

import static dev.tracemes.Support.*;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MesService {

  final JdbcTemplate db;

  MesService(JdbcTemplate db) {
    this.db = db;
  }

  Map<String, Object> one(String sql, Object... args) {
    var r = db.queryForList(sql, args);
    require(!r.isEmpty(), 404, "NOT_FOUND", "대상을 찾을 수 없습니다.");
    return r.get(0);
  }

  Timestamp now() {
    return Timestamp.from(Instant.now());
  }

  void audit(Actor a, String action, String entity, Object detail) {
    db.update(
      "insert into audit_log values(?,?,?,?,?,?)",
      id(),
      a.id(),
      action,
      entity,
      json(detail),
      now()
    );
  }

  void machineLock(String machine) {
    one("select * from machine where id=? for update", machine);
  }

  Map<String, Object> lockOrder(String order) {
    var m = one("select machine_id from work_order where id=?", order);
    machineLock(m.get("machine_id").toString());
    return one("select * from work_order where id=? for update", order);
  }

  List<Map<String, Object>> buckets(String order) {
    return db.queryForList(
      "select bucket,sum(raw_qty)::bigint as raw_qty,sum(delta)::bigint as delta,sum(raw_qty+delta)::bigint as effective_qty" +
        " from (select bucket,sum(pieces) as raw_qty,0::bigint as delta" +
        " from machine_event where order_id=?" +
        " group by bucket union all select e.bucket,0::bigint,sum(e.delta)" +
        " from adjustment_entry e join adjustment a on a.id=e.adjustment_id" +
        " where a.order_id=? and a.state='APPROVED'" +
        " group by e.bucket) q group by bucket" +
        " order by bucket",
      order,
      order
    );
  }

  long total(String order) {
    return buckets(order)
      .stream()
      .mapToLong(b -> n(b.get("effective_qty")))
      .sum();
  }

  long rawTotal(String order) {
    return db.queryForObject(
      "select coalesce(sum(pieces),0) from machine_event where order_id=?",
      Long.class,
      order
    );
  }

  long value(String order, String bucket) {
    return buckets(order)
      .stream()
      .filter(b -> b.get("bucket").equals(bucket))
      .mapToLong(b -> n(b.get("effective_qty")))
      .findFirst()
      .orElse(0);
  }

  void changed(String order) {
    db.update(
      "update work_order set revision=revision+1,release_state='PENDING',release_revision=null where id=?",
      order
    );
  }

  void snapshot(String order) {
    var o = one("select * from work_order where id=?", order);
    if (o.get("state").equals("COMPLETED")) db.update(
      "insert into order_snapshot values(?,?,?,?,?)",
      id(),
      order,
      o.get("revision"),
      json(Map.of("raw", rawTotal(order), "effective", total(order), "buckets", buckets(order))),
      now()
    );
  }

  String finding(String order, String event, String code, String message, Object details) {
    String id = id();
    db.update(
      "insert into data_finding(id,order_id,event_id,code,message,details,created_at) values(?,?,?,?,?,?,?)",
      id,
      order,
      event,
      code,
      message,
      json(details),
      now()
    );
    return id;
  }

  public Map<String, Object> state(Actor actor) {
    var orders = db.queryForList(
      "select o.*,p.name as product_name,m.name as machine_name" +
        " from work_order o join product p on p.id=o.product_id" +
        " join machine m on m.id=o.machine_id" +
        " order by o.created_at desc limit 100"
    );
    for (var o : orders) {
      String id = o.get("id").toString();
      o.put("raw_qty", rawTotal(id));
      o.put("effective_qty", total(id));
      o.put("buckets", buckets(id));
      o.put(
        "packed_qty",
        db.queryForObject(
          "select coalesce(sum(qty),0) from package where order_id=?",
          Long.class,
          id
        )
      );
      var ins = db.queryForList(
        "select * from inspection where order_id=? order by created_at desc,id desc limit 1",
        id
      );
      o.put("inspection", ins.isEmpty() ? null : ins.get(0));
    }
    var machines = db.queryForList(
      "select *,case when last_received is null then 'UNKNOWN' when last_received<current_timestamp-interval '30 seconds' then 'STALE' else 'ONLINE' end as connection" +
        " from machine order by id"
    );
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("user", actor);
    result.put("orders", orders);
    result.put("machines", machines);
    result.put("products", db.queryForList("select * from product order by id"));
    result.put("molds", db.queryForList("select * from mold order by id"));
    result.put("materials", db.queryForList("select * from material_lot order by id"));
    result.put(
      "drying",
      db.queryForList("select * from drying_batch order by created_at desc limit 100")
    );
    result.put(
      "charges",
      db.queryForList("select * from material_charge order by created_at desc limit 200")
    );
    var findings = db.queryForList("select * from data_finding order by created_at desc limit 100");
    for (var f : findings) f.put("details", obj(f.get("details").toString()));
    result.put("findings", findings);
    var adjs = db.queryForList("select * from adjustment order by created_at desc limit 100");
    for (var a : adjs)
      a.put(
        "entries",
        db.queryForList(
          "select * from adjustment_entry where adjustment_id=? order by bucket",
          a.get("id")
        )
      );
    result.put("adjustments", adjs);
    result.put("issues", recentIssues());
    result.put(
      "packages",
      db.queryForList("select * from package order by created_at desc limit 100")
    );
    result.put(
      "audit",
      db.queryForList("select * from audit_log order by created_at desc limit 80")
    );
    result.put("serverTime", Instant.now());
    return result;
  }

  @Transactional
  public Map<String, Object> createOrder(Actor actor, Map<String, Object> b) {
    actor.admin();
    String machine = str(b, "machineId"),
      product = str(b, "productId"),
      mold = str(b, "moldId");
    machineLock(machine);
    one("select * from product where id=?", product);
    var md = one("select * from mold where id=?", mold);
    int plan = integer(b, "planQty", 1, 10000000),
      cav = integer(b, "cavities", 1, (int) n(md.get("cavities")));
    double cycle = decimal(b, "cycleSec", 1, 3600);
    String order = "WO-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    db.update(
      "insert into work_order(id,product_id,machine_id,mold_id,plan_qty,cavity_count,cycle_sec,recipe_revision,created_at)" +
        " values(?,?,?,?,?,?,?,?,?)",
      order,
      product,
      machine,
      mold,
      plan,
      cav,
      cycle,
      "DEMO-R1",
      now()
    );
    audit(actor, "ORDER_CREATED", order, b);
    return Map.of("id", order);
  }

  @Transactional
  public Map<String, Object> orderAction(
    Actor actor,
    String id,
    String action,
    Map<String, Object> body
  ) {
    var o = lockOrder(id);
    String state = o.get("state").toString(),
      target;
    switch (action) {
      case "start":
        require(state.equals("PLANNED"), 409, "STATE", "계획 상태만 시작할 수 있습니다.");
        require(
          db.queryForObject(
            "select count(*) from work_order where machine_id=? and state in ('RUNNING','PAUSED')",
            Integer.class,
            o.get("machine_id")
          ) == 0,
          409,
          "MACHINE_BUSY",
          "설비에 이미 진행 중인 작업이 있습니다."
        );
        require(
          db.queryForObject(
            "select count(*) from material_charge c" +
              " join material_lot l on l.id=c.lot_id" +
              " join drying_batch d on d.id=c.drying_id" +
              " where c.order_id=? and l.status='AVAILABLE' and d.status='PASS'",
            Integer.class,
            id
          ) > 0,
          409,
          "MATERIAL_REQUIRED",
          "사용 가능한 자재와 합격 건조 배치를 먼저 투입하세요."
        );
        target = "RUNNING";
        db.update("update work_order set started_at=? where id=?", now(), id);
        break;
      case "pause":
        require(state.equals("RUNNING"), 409, "STATE", "진행 중에만 일시정지할 수 있습니다.");
        target = "PAUSED";
        break;
      case "resume":
        require(state.equals("PAUSED"), 409, "STATE", "일시정지 상태만 재개할 수 있습니다.");
        target = "RUNNING";
        db.update(
          "update work_order set last_counter=null,last_seq=null,last_source_at=null,source_session=null,counter_kind=null" +
            " where id=?",
          id
        );
        break;
      case "complete":
        require(
          Set.of("RUNNING", "PAUSED").contains(state),
          409,
          "STATE",
          "진행 또는 일시정지 상태만 완료할 수 있습니다."
        );
        target = "COMPLETED";
        db.update("update work_order set completed_at=? where id=?", now(), id);
        break;
      case "cancel":
        actor.admin();
        require(state.equals("PLANNED"), 409, "STATE", "계획 상태만 취소할 수 있습니다.");
        require(
          db.queryForObject(
            "select count(*) from material_charge where order_id=?",
            Integer.class,
            id
          ) == 0,
          409,
          "CHARGED",
          "자재가 투입된 지시는 취소할 수 없습니다. 투입 전 취소하세요."
        );
        target = "CANCELLED";
        break;
      default:
        throw error(400, "ACTION", "지원하지 않는 작업입니다.");
    }
    db.update("update work_order set state=? where id=?", target, id);
    db.update(
      "update machine set active_order_id=? where id=?",
      Set.of("RUNNING", "PAUSED").contains(target) ? id : null,
      o.get("machine_id")
    );
    audit(actor, "ORDER_" + action.toUpperCase(), id, Map.of("before", state, "after", target));
    if (target.equals("COMPLETED")) snapshot(id);
    return Map.of("state", target);
  }

  @Transactional
  public Map<String, Object> createMaterial(Actor a, Map<String, Object> b) {
    a.admin();
    String id = "RESIN-" + id().substring(0, 8);
    double qty = decimal(b, "qtyKg", 0.001, 100000);
    db.update(
      "insert into material_lot values(?,?,?,?,0,'AVAILABLE')",
      id,
      str(b, "grade"),
      str(b, "supplierLot"),
      qty
    );
    audit(a, "MATERIAL_RECEIVED", id, b);
    return Map.of("id", id);
  }

  @Transactional
  public Map<String, Object> materialStatus(Actor a, String id, Map<String, Object> b) {
    a.admin();
    one("select * from material_lot where id=? for update", id);
    String status = str(b, "status");
    require(
      Set.of("AVAILABLE", "HOLD", "REJECTED").contains(status),
      400,
      "STATUS",
      "유효하지 않은 자재 상태입니다."
    );
    str(b, "reason");
    db.update("update material_lot set status=? where id=?", status, id);
    audit(a, "MATERIAL_STATUS", id, b);
    return Map.of("status", status);
  }

  @Transactional
  public Map<String, Object> dry(Actor a, Map<String, Object> b) {
    String lot = str(b, "lotId");
    one("select * from material_lot where id=?", lot);
    int minutes = integer(b, "minutes", 1, 1440);
    double temp = decimal(b, "temperature", 0, 300),
      moisture = decimal(b, "moisture", 0, 100);
    String status =
      minutes >= 240 && temp >= 100 && temp <= 120 && moisture <= 0.04 ? "PASS" : "FAIL";
    String id = "DRY-" + id().substring(0, 8);
    db.update(
      "insert into drying_batch values(?,?,?,?,?,?,?,?)",
      id,
      lot,
      minutes,
      temp,
      moisture,
      status,
      a.id(),
      now()
    );
    audit(
      a,
      "DRYING_RECORDED",
      id,
      Map.of("policy", "DEMO-R1; 실제 재질 승인 조건 아님", "result", status)
    );
    return Map.of("id", id, "status", status);
  }

  @Transactional
  public Map<String, Object> charge(Actor a, String order, Map<String, Object> b) {
    var o = lockOrder(order);
    require(
      o.get("state").equals("PLANNED"),
      409,
      "STATE",
      "MVP는 시작 전 단일 자재 Lot 투입만 지원합니다."
    );
    require(
      db.queryForObject(
        "select count(*) from material_charge where order_id=?",
        Integer.class,
        order
      ) == 0,
      409,
      "SINGLE_LOT",
      "이 MVP에서는 지시당 한 번만 투입합니다."
    );
    String lot = str(b, "lotId"),
      dry = str(b, "dryingId");
    var l = one("select * from material_lot where id=? for update", lot);
    var d = one("select * from drying_batch where id=?", dry);
    var p = one("select * from product where id=?", o.get("product_id"));
    require(
      l.get("status").equals("AVAILABLE"),
      409,
      "LOT_BLOCKED",
      "보류·불합격 자재는 투입할 수 없습니다."
    );
    require(
      l.get("grade").equals(p.get("material_grade")),
      409,
      "GRADE",
      "제품과 자재 등급이 다릅니다."
    );
    require(
      d.get("lot_id").equals(lot) && d.get("status").equals("PASS"),
      409,
      "DRYING",
      "해당 Lot의 합격 건조 기록이 필요합니다."
    );
    double qty = decimal(b, "qtyKg", 0.001, 100000);
    require(
      ((Number) l.get("received_kg")).doubleValue() -
        ((Number) l.get("used_kg")).doubleValue() +
        1e-8 >=
        qty,
      409,
      "STOCK",
      "가용 자재 수량을 초과했습니다."
    );
    String id = id();
    db.update("update material_lot set used_kg=used_kg+? where id=?", qty, lot);
    db.update("insert into material_charge values(?,?,?,?,?,?)", id, order, lot, dry, qty, now());
    audit(a, "MATERIAL_CHARGED", order, b);
    return Map.of("id", id);
  }

  @Transactional
  public Map<String, Object> ingest(Map<String, Object> b) {
    String event = str(b, "eventId"),
      order = str(b, "orderId"),
      machine = str(b, "machineId"),
      session = str(b, "session"),
      kind = str(b, "counterKind");
    require(
      event.length() <= 100 && session.length() <= 80,
      400,
      "LENGTH",
      "식별자가 너무 깁니다."
    );
    require(
      Set.of("CYCLES", "PARTS").contains(kind),
      400,
      "KIND",
      "카운터 단위를 CYCLES 또는 PARTS로 지정하세요."
    );
    long counter = num(b, "counter"),
      seq = num(b, "seq");
    require(
      counter >= 0 && counter <= 1000000000 && seq >= 0,
      400,
      "COUNTER",
      "카운터·순번 범위를 확인하세요."
    );
    Instant at = time(b, "sourceTime");
    require(
      at.isBefore(Instant.now().plusSeconds(300)),
      400,
      "FUTURE_TIME",
      "원천 시각이 현재보다 너무 앞서 있습니다."
    );
    String canonical = json(new TreeMap<>(b)),
      hash = sha(canonical);
    var o = lockOrder(order);
    require(
      o.get("machine_id").equals(machine),
      409,
      "MACHINE",
      "작업지시의 설비와 일치하지 않습니다."
    );
    var duplicate = db.queryForList("select * from machine_event where id=?", event);
    if (!duplicate.isEmpty()) {
      require(
        duplicate.get(0).get("payload_hash").equals(hash),
        409,
        "EVENT_CONFLICT",
        "동일 이벤트 ID에 다른 데이터가 있습니다."
      );
      return Map.of(
        "duplicated",
        true,
        "pieces",
        duplicate.get(0).get("pieces"),
        "disposition",
        duplicate.get(0).get("disposition")
      );
    }
    long pieces = 0,
      delta = 0;
    String disposition = "COUNTED",
      code = null;
    Map<String, Object> details = new LinkedHashMap<>();
    boolean advance = true;
    Instant prev =
      o.get("last_source_at") == null ? null : ((Timestamp) o.get("last_source_at")).toInstant();
    if (!o.get("state").equals("RUNNING")) {
      disposition = "NOT_RUNNING";
      code = "UNATTRIBUTED";
      advance = false;
    } else if (o.get("last_counter") == null) {
      disposition = "BASELINE";
    } else if (!session.equals(o.get("source_session"))) {
      disposition = "BASELINE";
      code = "SESSION_CHANGED";
    } else if (!kind.equals(o.get("counter_kind"))) {
      disposition = "QUARANTINED";
      code = "COUNTER_KIND_CHANGED";
      advance = false;
    } else if (seq <= n(o.get("last_seq")) || !at.isAfter(prev)) {
      disposition = "OUT_OF_ORDER";
      code = "OUT_OF_ORDER";
      advance = false;
    } else {
      double elapsed = Duration.between(prev, at).toMillis() / 1000.0,
        cycle = ((Number) o.get("cycle_sec")).doubleValue();
      long factor = kind.equals("CYCLES") ? n(o.get("cavity_count")) : 1;
      double allowed =
        Math.ceil(elapsed / cycle) * 1.5 * (kind.equals("PARTS") ? n(o.get("cavity_count")) : 1);
      delta = counter - n(o.get("last_counter"));
      if (delta < 0) {
        long max = b.containsKey("counterMax") ? num(b, "counterMax") : -1;
        long rollover =
          max >= n(o.get("last_counter")) && max >= counter
            ? max - n(o.get("last_counter")) + counter + 1
            : Long.MAX_VALUE;
        if (rollover <= allowed) {
          delta = rollover;
        } else {
          delta = 0;
          code = "COUNTER_RESET";
          disposition = "RESET";
        }
      }
      pieces = delta * factor;
      if (delta > allowed) {
        code = "COUNT_SPIKE";
        disposition = "REVIEW_REQUIRED";
      } else if (code == null && elapsed >= 90) {
        code = "DATA_GAP";
        details.put("from", prev.toString());
        details.put("to", at.toString());
        details.put("pieces", pieces);
        details.put("candidate", allocation(prev, at, delta, factor));
      }
    }
    db.update(
      "insert into machine_event values(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
      event,
      machine,
      order,
      session,
      seq,
      Timestamp.from(at),
      now(),
      counter,
      kind,
      pieces,
      bucket(at),
      disposition,
      canonical,
      hash
    );
    db.update(
      "update machine set communication_status='ONLINE',last_received=? where id=?",
      now(),
      machine
    );
    if (advance) db.update(
      "update work_order set last_counter=?,last_seq=?,last_source_at=?,source_session=?,counter_kind=?" +
        " where id=?",
      counter,
      seq,
      Timestamp.from(at),
      session,
      kind,
      order
    );
    if (pieces > 0) changed(order);
    if (code != null) finding(
      order,
      event,
      code,
      switch (code) {
        case "DATA_GAP" -> "수신 공백 뒤 누적 수량이 복구됐습니다. 시간대 배분을 검토하세요.";
        case "COUNT_SPIKE" -> "경과시간으로 설명되지 않는 수량 증가입니다.";
        case "COUNTER_RESET" -> "카운터가 감소했습니다. 자동으로 더하지 않았습니다.";
        case "OUT_OF_ORDER" -> "순번 또는 원천 시각이 역행해 집계에서 제외했습니다.";
        case "UNATTRIBUTED" -> "진행 중이 아닌 지시의 이벤트를 보존하고 집계에서 제외했습니다.";
        default -> "카운터 세션·단위 변경을 확인하세요.";
      },
      details
    );
    return Map.of(
      "duplicated",
      false,
      "pieces",
      pieces,
      "disposition",
      disposition,
      "finding",
      code == null ? "" : code
    );
  }

  static Map<String, Long> allocation(Instant from, Instant to, long delta, long factor) {
    TreeMap<String, Long> seconds = new TreeMap<>();
    Instant cursor = from;
    while (cursor.isBefore(to)) {
      Instant end = cursor
        .atZone(ZoneId.of("Asia/Seoul"))
        .withMinute(0)
        .withSecond(0)
        .withNano(0)
        .plusHours(1)
        .toInstant();
      if (end.isAfter(to)) end = to;
      seconds.merge(bucket(cursor), Duration.between(cursor, end).toMillis(), Long::sum);
      cursor = end;
    }
    long duration = Duration.between(from, to).toMillis();
    TreeMap<String, Long> result = new TreeMap<>();
    Map<String, Long> rem = new HashMap<>();
    long assigned = 0;
    for (var e : seconds.entrySet()) {
      long units = (delta * e.getValue()) / duration;
      result.put(e.getKey(), units);
      assigned += units;
      rem.put(e.getKey(), (delta * e.getValue()) % duration);
    }
    var sorted = new ArrayList<>(seconds.keySet());
    sorted.sort(
      Comparator.<String>comparingLong(rem::get).reversed().thenComparing(Comparator.naturalOrder())
    );
    for (int i = 0; i < delta - assigned; i++) result.merge(sorted.get(i), 1L, Long::sum);
    result.merge(bucket(to), -delta, Long::sum);
    result.replaceAll((k, v) -> v * factor);
    result.values().removeIf(v -> v == 0);
    return result;
  }

  @Transactional
  public Map<String, Object> requestAdjustment(Actor a, String order, Map<String, Object> b) {
    var o = lockOrder(order);
    require(
      !Set.of("PLANNED", "CANCELLED").contains(o.get("state")),
      409,
      "STATE",
      "생산 이력이 있는 지시만 보정할 수 있습니다."
    );
    String reason = str(b, "reason"),
      evidence = str(b, "evidence"),
      fid = optional(b, "findingId", "");
    if (!fid.isEmpty()) require(
      one("select * from data_finding where id=?", fid).get("order_id").equals(order),
      409,
      "FINDING",
      "지시와 발견 사항이 일치하지 않습니다."
    );
    require(b.get("entries") instanceof List<?>, 400, "ENTRIES", "보정 항목이 필요합니다.");
    var entries = (List<?>) b.get("entries");
    require(
      !entries.isEmpty() && entries.size() <= 48,
      400,
      "ENTRIES",
      "1~48개 시간대만 보정할 수 있습니다."
    );
    String id = id();
    boolean estimated = Boolean.TRUE.equals(b.get("estimated"));
    db.update(
      "insert into adjustment(id,order_id,finding_id,requested_by,reason,evidence,expected_revision,estimated,created_at)" +
        " values(?,?,?,?,?,?,?,?,?)",
      id,
      order,
      fid.isEmpty() ? null : fid,
      a.id(),
      reason,
      evidence,
      o.get("revision"),
      estimated,
      now()
    );
    long sum = 0;
    Set<String> unique = new HashSet<>();
    for (Object raw : entries) {
      require(raw instanceof Map<?, ?>, 400, "ENTRY", "보정 형식을 확인하세요.");
      @SuppressWarnings("unchecked")
      var e = (Map<String, Object>) raw;
      String buck = str(e, "bucket");
      try {
        buck = bucket(OffsetDateTime.parse(buck).toInstant());
      } catch (Exception ex) {
        throw error(400, "BUCKET", "시간대 형식을 확인하세요.");
      }
      long delta = num(e, "delta");
      require(
        delta != 0 && Math.abs(delta) <= 10000000 && unique.add(buck),
        400,
        "DELTA",
        "중복 시간대 또는 유효하지 않은 보정 수량입니다."
      );
      long before = value(order, buck);
      require(before + delta >= 0, 409, "NEGATIVE", "보정 후 수량이 음수입니다.");
      sum += delta;
      db.update("insert into adjustment_entry values(?,?,?,?,?)", id(), id, buck, delta, before);
    }
    require(
      !estimated || sum == 0,
      400,
      "CONSERVATION",
      "추정 재배치 보정의 합계는 0이어야 합니다."
    );
    require(total(order) + sum >= 0, 409, "NEGATIVE", "총수량은 음수가 될 수 없습니다.");
    audit(a, "ADJUSTMENT_REQUESTED", id, b);
    return Map.of("id", id);
  }

  @Transactional
  public Map<String, Object> review(Actor actor, String id, Map<String, Object> b) {
    actor.admin();
    var initial = one("select order_id from adjustment where id=?", id);
    String order = initial.get("order_id").toString();
    var o = lockOrder(order);
    var a = one("select * from adjustment where id=? for update", id);
    String action = str(b, "action"),
      note = str(b, "note");
    require(
      Set.of("approve", "reject").contains(action),
      400,
      "ACTION",
      "승인 또는 반려를 선택하세요."
    );
    require(
      !a.get("requested_by").equals(actor.id()),
      403,
      "SELF_APPROVAL",
      "자신이 요청한 보정을 검토할 수 없습니다."
    );
    String target = action.equals("approve") ? "APPROVED" : "REJECTED";
    if (a.get("state").equals(target)) return Map.of("state", target, "duplicated", true);
    require(
      a.get("state").equals("REQUESTED"),
      409,
      "TERMINAL",
      "종결된 요청은 변경할 수 없습니다."
    );
    if (action.equals("approve")) {
      require(
        n(a.get("expected_revision")) == n(o.get("revision")),
        409,
        "STALE_REVISION",
        "요청 이후 실적이 변경됐습니다. 최신 값으로 새 요청을 작성하세요."
      );
      var entries = db.queryForList("select * from adjustment_entry where adjustment_id=?", id);
      long delta = 0;
      for (var e : entries) {
        long current = value(order, e.get("bucket").toString());
        require(
          current == n(e.get("before_qty")),
          409,
          "STALE_VALUE",
          "요청 당시 수량과 현재 수량이 다릅니다."
        );
        require(
          current + n(e.get("delta")) >= 0,
          409,
          "NEGATIVE",
          "보정 후 시간대 수량이 음수입니다."
        );
        delta += n(e.get("delta"));
      }
      long packed = db.queryForObject(
        "select coalesce(sum(qty),0) from package where order_id=?",
        Long.class,
        order
      );
      require(
        total(order) + delta >= packed,
        409,
        "PACKED",
        "보정 후 총수량이 포장 수량보다 작습니다."
      );
    }
    db.update(
      "update adjustment set state=?,approved_by=?,review_note=?,reviewed_at=? where id=?",
      target,
      actor.id(),
      note,
      now(),
      id
    );
    if (action.equals("approve")) {
      changed(order);
      if (a.get("finding_id") != null) db.update(
        "update data_finding set state='RESOLVED',resolution=? where id=?",
        "보정 승인 " + id,
        a.get("finding_id")
      );
      snapshot(order);
    }
    audit(actor, "ADJUSTMENT_" + target, id, Map.of("note", note));
    return Map.of("state", target, "duplicated", false);
  }

  @Transactional
  public Map<String, Object> resolveFinding(Actor a, String id, Map<String, Object> b) {
    var f = one("select * from data_finding where id=?", id);
    lockOrder(f.get("order_id").toString());
    String state = str(b, "state"),
      reason = str(b, "reason");
    require(
      Set.of("ACKNOWLEDGED", "RESOLVED", "DISMISSED").contains(state),
      400,
      "STATE",
      "상태를 확인하세요."
    );
    if (!state.equals("ACKNOWLEDGED")) a.admin();
    db.update("update data_finding set state=?,resolution=? where id=?", state, reason, id);
    audit(a, "FINDING_" + state, id, b);
    return Map.of("state", state);
  }

  @Transactional
  public Map<String, Object> issue(Actor a, Map<String, Object> b) {
    String order = str(b, "orderId");
    lockOrder(order);
    String fid = optional(b, "findingId", "");
    if (!fid.isEmpty()) require(
      one("select * from data_finding where id=?", fid).get("order_id").equals(order),
      409,
      "FINDING",
      "지시가 다릅니다."
    );
    String id = id();
    db.update(
      "insert into issue_ticket(id,order_id,finding_id,title,assignee,created_at) values(?,?,?,?,?,?)",
      id,
      order,
      fid.isEmpty() ? null : fid,
      str(b, "title"),
      a.id(),
      now()
    );
    audit(a, "ISSUE_CREATED", id, b);
    return Map.of("id", id);
  }

  List<Map<String, Object>> recentIssues() {
    // Same snapshot for the ticket and its history, independent of the global 80-event log.
    var rows = db.queryForList(
      """
      SELECT t.*, COALESCE((
        SELECT json_agg(json_build_object('actor',a.actor,'action',a.action,
          'at',a.created_at,'note',a.detail::json->>'note') ORDER BY a.created_at,a.id)
        FROM audit_log a WHERE a.entity_id=t.id AND a.action IN
         ('ISSUE_CREATED','ISSUE_IN_PROGRESS','ISSUE_RESOLVED','ISSUE_REOPENED')
      )::text,'[]') AS history
      FROM (SELECT * FROM issue_ticket ORDER BY created_at DESC,id LIMIT 100) t
      ORDER BY t.created_at DESC,t.id
      """
    );
    for (var row : rows) {
      try {
        row.put("history", JSON.readValue(row.get("history").toString(), List.class));
      } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
        throw new IllegalStateException(e);
      }
    }
    return rows;
  }

  @Transactional
  public Map<String, Object> issueAction(Actor a, String id, Map<String, Object> b) {
    var ticket = one("select * from issue_ticket where id=? for update", id);
    String previous = ticket.get("state").toString(),
      requested = str(b, "state"),
      note = str(b, "note");
    long revision = n(ticket.get("revision"));
    require(
      !b.containsKey("expectedRevision") || num(b, "expectedRevision") == revision,
      409,
      "STALE_TICKET",
      "다른 조치가 저장되었습니다. 창을 닫고 최신 기록을 확인하세요."
    );
    boolean reopen = requested.equals("REOPEN");
    require(
      reopen || Set.of("IN_PROGRESS", "RESOLVED").contains(requested),
      400,
      "STATE",
      "상태를 확인하세요."
    );
    require(
      reopen == previous.equals("RESOLVED"),
      409,
      "TICKET_STATE",
      reopen
        ? "해결한 티켓만 다시 조사할 수 있습니다."
        : "해결된 티켓은 재조사 사유를 먼저 기록하세요."
    );
    String state = reopen ? "IN_PROGRESS" : requested;
    Timestamp at = now();
    db.update(
      "update issue_ticket set state=?,action_note=?,resolved_at=?,revision=revision+1 where id=?",
      state,
      note,
      state.equals("RESOLVED") ? at : null,
      id
    );
    db.update(
      "insert into audit_log(id,actor,action,entity_id,detail,created_at) values(?,?,?,?,?,?)",
      id(),
      a.id(),
      reopen ? "ISSUE_REOPENED" : "ISSUE_" + state,
      id,
      json(Map.of("from", previous, "state", state, "note", note, "revision", revision + 1)),
      at
    );
    return Map.of("state", state, "revision", revision + 1);
  }

  @Transactional
  public Map<String, Object> inspect(Actor a, String order, Map<String, Object> b) {
    var o = lockOrder(order);
    require(
      o.get("state").equals("COMPLETED"),
      409,
      "STATE",
      "MVP 전수 판정은 작업 완료 후 기록합니다."
    );
    int good = integer(b, "goodQty", 0, 10000000),
      bad = integer(b, "badQty", 0, 10000000),
      sample = integer(b, "sampleQty", 0, 10000000),
      hold = integer(b, "holdQty", 0, 10000000);
    require(
      (long) good + bad + sample + hold == total(order),
      409,
      "QUANTITY",
      "합격+불합격+시험편+보류의 합계가 유효 생산량과 같아야 합니다."
    );
    long packed = db.queryForObject(
      "select coalesce(sum(qty),0) from package where order_id=?",
      Long.class,
      order
    );
    require(
      good >= packed,
      409,
      "PACKED",
      "이미 포장된 수량보다 합격 수량이 적습니다. 포장 격리 조치가 필요합니다."
    );
    String id = id();
    db.update(
      "insert into inspection values(?,?,?,?,?,?,?,?,?,?,?)",
      id,
      order,
      o.get("revision"),
      good,
      bad,
      sample,
      hold,
      json(b.getOrDefault("defects", List.of())),
      str(b, "note"),
      a.id(),
      now()
    );
    db.update(
      "update work_order set release_state=?,release_revision=null where id=?",
      hold > 0 ? "HOLD" : "PENDING",
      order
    );
    audit(a, "INSPECTION_RECORDED", id, b);
    return Map.of("id", id);
  }

  @Transactional
  public Map<String, Object> release(Actor a, String order) {
    a.admin();
    var o = lockOrder(order);
    require(
      o.get("state").equals("COMPLETED"),
      409,
      "STATE",
      "완료된 지시만 출하 승인할 수 있습니다."
    );
    var i = one(
      "select * from inspection where order_id=? order by created_at desc,id desc limit 1",
      order
    );
    require(
      n(i.get("order_revision")) == n(o.get("revision")),
      409,
      "INSPECTION_STALE",
      "실적 보정 후 검사 수량을 다시 확인하세요."
    );
    require(n(i.get("hold_qty")) == 0, 409, "HOLD", "보류 수량이 남아 있습니다.");
    require(
      db.queryForObject(
        "select count(*) from data_finding where order_id=? and state in ('OPEN','ACKNOWLEDGED')",
        Integer.class,
        order
      ) == 0,
      409,
      "OPEN_FINDINGS",
      "미해결 데이터 검토 사항이 남아 있습니다."
    );
    require(
      db.queryForObject(
        "select count(*) from material_charge c" +
          " join material_lot l on l.id=c.lot_id" +
          " where c.order_id=? and l.status<>'AVAILABLE'",
        Integer.class,
        order
      ) == 0,
      409,
      "MATERIAL_HOLD",
      "사용한 자재 Lot이 보류 또는 불합격입니다."
    );
    db.update(
      "update work_order set release_state='RELEASED',release_revision=revision where id=?",
      order
    );
    audit(a, "ORDER_RELEASED", order, Map.of("revision", o.get("revision")));
    return Map.of("state", "RELEASED");
  }

  @Transactional
  public Map<String, Object> pack(Actor a, String order, Map<String, Object> b) {
    var o = lockOrder(order);
    require(
      o.get("release_state").equals("RELEASED") &&
        n(o.get("release_revision")) == n(o.get("revision")),
      409,
      "NOT_RELEASED",
      "최신 검사·실적에 대한 출하 승인이 필요합니다."
    );
    var lots = db.queryForList(
      "select l.* from material_charge c" +
        " join material_lot l on l.id=c.lot_id" +
        " where c.order_id=? for update of l",
      order
    );
    require(
      lots.stream().allMatch(l -> l.get("status").equals("AVAILABLE")),
      409,
      "MATERIAL_HOLD",
      "원자재 보류로 포장을 차단했습니다."
    );
    var i = one(
      "select * from inspection where order_id=? order by created_at desc,id desc limit 1",
      order
    );
    long packed = db.queryForObject(
      "select coalesce(sum(qty),0) from package where order_id=?",
      Long.class,
      order
    );
    int qty = integer(b, "qty", 1, 10000000);
    require(
      packed + qty <= n(i.get("good_qty")),
      409,
      "OVER_PACK",
      "포장 수량이 합격 수량을 초과합니다."
    );
    String id = "BOX-" + id().substring(0, 8).toUpperCase();
    db.update(
      "insert into package(id,order_id,qty,packed_by,created_at) values(?,?,?,?,?)",
      id,
      order,
      qty,
      a.id(),
      now()
    );
    db.update(
      "insert into label_history values(?,?,?,?,?,?)",
      id(),
      id,
      1,
      "최초 출력",
      a.id(),
      now()
    );
    audit(a, "PACKAGE_CREATED", id, b);
    return Map.of("id", id);
  }

  @Transactional
  public Map<String, Object> reprint(Actor a, String pack, Map<String, Object> b) {
    var p = one("select * from package where id=?", pack);
    lockOrder(p.get("order_id").toString());
    p = one("select * from package where id=? for update", pack);
    int rev = (int) n(p.get("label_revision")) + 1;
    db.update("update package set label_revision=? where id=?", rev, pack);
    db.update(
      "insert into label_history values(?,?,?,?,?,?)",
      id(),
      pack,
      rev,
      str(b, "reason"),
      a.id(),
      now()
    );
    audit(a, "LABEL_REPRINT", pack, b);
    return Map.of("revision", rev);
  }

  public Map<String, Object> trace(String query) {
    require(query.length() <= 100, 400, "QUERY", "검색어가 너무 깁니다.");
    var orders = db.queryForList(
      "select distinct o.* from work_order o" +
        " left join material_charge c on c.order_id=o.id" +
        " left join package p on p.order_id=o.id" +
        " where o.id=? or c.lot_id=? or p.id=?" +
        " order by o.created_at",
      query,
      query,
      query
    );
    var nodes = new ArrayList<Map<String, Object>>();
    for (var o : orders) {
      String id = o.get("id").toString();
      Map<String, Object> node = new LinkedHashMap<>(o);
      node.put(
        "materials",
        db.queryForList(
          "select l.*,c.qty_kg,c.drying_id" +
            " from material_charge c join material_lot l on l.id=c.lot_id" +
            " where c.order_id=?",
          id
        )
      );
      node.put("packages", db.queryForList("select * from package where order_id=?", id));
      node.put(
        "inspections",
        db.queryForList("select * from inspection where order_id=? order by created_at", id)
      );
      node.put(
        "snapshots",
        db.queryForList("select * from order_snapshot where order_id=? order by revision", id)
      );
      node.put("effective_qty", total(id));
      nodes.add(node);
    }
    return Map.of(
      "query",
      query,
      "orders",
      nodes,
      "precision",
      "LOT_LEVEL",
      "note",
      "개체별 추적이 아닌 단일 원자재 Lot·작업지시·포장 단위 추적입니다."
    );
  }

  public List<Map<String, Object>> events(String order) {
    one("select id from work_order where id=?", order);
    return db.queryForList(
      "select id,source_session,source_seq,source_at,received_at,counter_value,counter_kind,pieces,bucket,disposition" +
        " from machine_event where order_id=?" +
        " order by source_at desc limit 200",
      order
    );
  }
}
