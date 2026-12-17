package dev.tracemes;

import static dev.tracemes.Support.*;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Api {

  final MesService mes;
  final Auth auth;
  final Scenario scenario;
  final JdbcTemplate db;

  @Value("${trace.demo}")
  boolean demo;

  Api(MesService mes, Auth auth, Scenario scenario, JdbcTemplate db) {
    this.mes = mes;
    this.auth = auth;
    this.scenario = scenario;
    this.db = db;
  }

  Actor actor(HttpServletRequest r) {
    return (Actor) r.getAttribute("actor");
  }

  @GetMapping("/health")
  Map<String, Object> health() {
    db.queryForObject("select 1", Integer.class);
    return Map.of("status", "UP", "database", "PostgreSQL", "demo", demo, "version", "1.0.0");
  }

  @PostMapping("/auth/login")
  Map<String, Object> login(@RequestBody Map<String, Object> b, HttpServletRequest r) {
    return auth.login(b, r.getRemoteAddr());
  }

  @PostMapping("/auth/logout")
  Map<String, Object> logout(HttpServletRequest r) {
    db.update(
      "delete from auth_session where token_hash=?",
      sha(r.getHeader("Authorization").substring(7))
    );
    return Map.of("ok", true);
  }

  @GetMapping("/state")
  Map<String, Object> state(HttpServletRequest r) {
    return mes.state(actor(r));
  }

  @PostMapping("/orders")
  Map<String, Object> order(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    return mes.createOrder(actor(r), b);
  }

  @PostMapping("/orders/{id}/actions/{action}")
  Map<String, Object> orderAction(
    HttpServletRequest r,
    @PathVariable String id,
    @PathVariable String action,
    @RequestBody(required = false) Map<String, Object> b
  ) {
    return mes.orderAction(actor(r), id, action, b == null ? Map.of() : b);
  }

  @PostMapping("/materials")
  Map<String, Object> material(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    return mes.createMaterial(actor(r), b);
  }

  @PostMapping("/materials/{id}/status")
  Map<String, Object> materialStatus(
    HttpServletRequest r,
    @PathVariable String id,
    @RequestBody Map<String, Object> b
  ) {
    return mes.materialStatus(actor(r), id, b);
  }

  @PostMapping("/drying")
  Map<String, Object> dry(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    return mes.dry(actor(r), b);
  }

  @PostMapping("/orders/{id}/charges")
  Map<String, Object> charge(
    HttpServletRequest r,
    @PathVariable String id,
    @RequestBody Map<String, Object> b
  ) {
    return mes.charge(actor(r), id, b);
  }

  @PostMapping("/machine-events")
  ResponseEntity<Map<String, Object>> events(@RequestBody Map<String, Object> b) {
    var result = mes.ingest(b);
    return ResponseEntity.status(Boolean.TRUE.equals(result.get("duplicated")) ? 200 : 201).body(
      result
    );
  }

  @GetMapping("/orders/{id}/events")
  List<Map<String, Object>> events(@PathVariable String id) {
    return mes.events(id);
  }

  @PostMapping("/orders/{id}/adjustments")
  Map<String, Object> adjustment(
    HttpServletRequest r,
    @PathVariable String id,
    @RequestBody Map<String, Object> b
  ) {
    return mes.requestAdjustment(actor(r), id, b);
  }

  @PostMapping("/adjustments/{id}/review")
  Map<String, Object> review(
    HttpServletRequest r,
    @PathVariable String id,
    @RequestBody Map<String, Object> b
  ) {
    return mes.review(actor(r), id, b);
  }

  @PostMapping("/findings/{id}")
  Map<String, Object> finding(
    HttpServletRequest r,
    @PathVariable String id,
    @RequestBody Map<String, Object> b
  ) {
    return mes.resolveFinding(actor(r), id, b);
  }

  @PostMapping("/issues")
  Map<String, Object> issue(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    return mes.issue(actor(r), b);
  }

  @PostMapping("/issues/{id}")
  Map<String, Object> issueUpdate(
    HttpServletRequest r,
    @PathVariable String id,
    @RequestBody Map<String, Object> b
  ) {
    return mes.issueAction(actor(r), id, b);
  }

  @PostMapping("/orders/{id}/inspections")
  Map<String, Object> inspection(
    HttpServletRequest r,
    @PathVariable String id,
    @RequestBody Map<String, Object> b
  ) {
    return mes.inspect(actor(r), id, b);
  }

  @PostMapping("/orders/{id}/release")
  Map<String, Object> release(HttpServletRequest r, @PathVariable String id) {
    return mes.release(actor(r), id);
  }

  @PostMapping("/orders/{id}/packages")
  Map<String, Object> pack(
    HttpServletRequest r,
    @PathVariable String id,
    @RequestBody Map<String, Object> b
  ) {
    return mes.pack(actor(r), id, b);
  }

  @PostMapping("/packages/{id}/reprint")
  Map<String, Object> reprint(
    HttpServletRequest r,
    @PathVariable String id,
    @RequestBody Map<String, Object> b
  ) {
    return mes.reprint(actor(r), id, b);
  }

  @GetMapping("/trace")
  Map<String, Object> trace(@RequestParam String query) {
    return mes.trace(query);
  }

  @PostMapping("/demo/scenario")
  Map<String, Object> demo(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    return scenario.run(actor(r), b);
  }

  @GetMapping(value = "/export", produces = "application/json")
  ResponseEntity<String> export(HttpServletRequest r) {
    return ResponseEntity.ok()
      .header("Content-Disposition", "attachment; filename=trace-mes-evidence.json")
      .body(json(mes.state(actor(r))));
  }
}

@RestControllerAdvice
class Errors {

  @ExceptionHandler(ApiError.class)
  ResponseEntity<Map<String, Object>> handle(ApiError e) {
    return ResponseEntity.status(e.status).body(Map.of("code", e.code, "message", e.getMessage()));
  }

  @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
  ResponseEntity<Map<String, Object>> conflict(Exception e) {
    return ResponseEntity.status(409).body(
      Map.of(
        "code",
        "DB_CONSTRAINT",
        "message",
        "데이터 제약조건 충돌입니다. 최신 상태를 확인하세요."
      )
    );
  }

  @ExceptionHandler({
    org.springframework.http.converter.HttpMessageNotReadableException.class,
    org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
  })
  ResponseEntity<Map<String, Object>> bad(Exception e) {
    return ResponseEntity.badRequest().body(
      Map.of("code", "INVALID_REQUEST", "message", "요청 형식을 확인하세요.")
    );
  }
}
