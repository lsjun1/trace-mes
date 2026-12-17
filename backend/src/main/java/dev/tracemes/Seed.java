package dev.tracemes;

import static dev.tracemes.Support.*;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class Seed implements ApplicationRunner {

  final JdbcTemplate db;

  @Value("${trace.demo}")
  boolean demo;

  @Value("${trace.demo-password}")
  String password;

  Seed(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments a) {
    if (!demo) return;
    require(password.length() >= 12, 500, "CONFIG", "DEMO_PASSWORD는 12자 이상으로 설정하세요.");
    if (db.queryForObject("select count(*) from app_user", Integer.class) > 0) return;
    String hash = new BCryptPasswordEncoder().encode(password);
    db.update(
      "insert into app_user values('operator','operator','김현장 · 작업자','OPERATOR',?)",
      hash
    );
    db.update("insert into app_user values('manager','manager','박품질 · 관리자','ADMIN',?)", hash);
    db.update(
      "insert into app_user values('reviewer','reviewer','이검토 · 관리자','ADMIN',?)",
      hash
    );
    db.update("insert into machine(id,name) values('IM-01','사출 1호기'),('IM-02','사출 2호기')");
    db.update(
      "insert into product values('HSG-DEMO-001','비밀봉 커넥터 하우징','A','PBT-DEMO','공개 커넥터 자료를 참고한 가상 품목. 재질 등급·치수·생산조건은 실제 양산 사양이 아닙니다.')"
    );
    db.update("insert into mold values('MOLD-04','하우징 4캐비티 금형',4)");
    db.update(
      "insert into material_lot values('RESIN-001','PBT-DEMO','SUP-DEMO-001',100,0,'AVAILABLE'),('RESIN-HOLD','PBT-DEMO','SUP-DEMO-002',50,0,'HOLD')"
    );
    db.update(
      "insert into drying_batch values('DRY-001','RESIN-001',240,110,0.03,'PASS','operator',?)",
      Timestamp.from(Instant.now())
    );
    db.update(
      "insert into audit_log values(?,?,?,?,?,?)",
      id(),
      "SYSTEM",
      "DEMO_INITIALIZED",
      "factory",
      "가상 기준정보 생성. 모든 공정 수치·Lot은 데모 데이터입니다.",
      Timestamp.from(Instant.now())
    );
  }
}
