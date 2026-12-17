package dev.tracemes;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

final class Support {

  static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

  static String id() {
    return UUID.randomUUID().toString();
  }

  static String json(Object o) {
    try {
      return JSON.writeValueAsString(o);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static Map<String, Object> obj(String s) {
    try {
      return JSON.readValue(s, new TypeReference<>() {});
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String sha(String s) {
    try {
      return HexFormat.of().formatHex(
        MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))
      );
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String str(Map<String, Object> m, String k) {
    Object v = m.get(k);
    if (v == null || v.toString().isBlank()) throw error(400, "REQUIRED", k + " 값이 필요합니다.");
    return v.toString().trim();
  }

  static String optional(Map<String, Object> m, String k, String d) {
    return m.get(k) == null ? d : m.get(k).toString().trim();
  }

  static long num(Map<String, Object> m, String k) {
    try {
      var n = new java.math.BigDecimal(str(m, k));
      return n.longValueExact();
    } catch (ApiError e) {
      throw e;
    } catch (Exception e) {
      throw error(400, "NUMBER", k + "는 정수여야 합니다.");
    }
  }

  static int integer(Map<String, Object> m, String k, int min, int max) {
    long n = num(m, k);
    if (n < min || n > max) throw error(400, "RANGE", k + " 범위: " + min + " ~ " + max);
    return (int) n;
  }

  static double decimal(Map<String, Object> m, String k, double min, double max) {
    try {
      double d = Double.parseDouble(str(m, k));
      if (!Double.isFinite(d) || d < min || d > max) throw new Exception();
      return d;
    } catch (Exception e) {
      throw error(400, "RANGE", k + " 값의 범위를 확인하세요.");
    }
  }

  static Instant time(Map<String, Object> m, String k) {
    try {
      return Instant.parse(str(m, k));
    } catch (Exception e) {
      throw error(400, "TIME", k + "는 UTC ISO-8601 시각이어야 합니다.");
    }
  }

  static long n(Object v) {
    return v == null ? 0 : ((Number) v).longValue();
  }

  static String bucket(Instant at) {
    return at
      .atZone(ZoneId.of("Asia/Seoul"))
      .withMinute(0)
      .withSecond(0)
      .withNano(0)
      .toOffsetDateTime()
      .toString();
  }

  static ApiError error(int status, String code, String message) {
    return new ApiError(status, code, message);
  }

  static void require(boolean condition, int status, String code, String message) {
    if (!condition) throw error(status, code, message);
  }

  record Actor(String id, String name, String role) {
    void admin() {
      require(role.equals("ADMIN"), 403, "FORBIDDEN", "관리자 권한이 필요합니다.");
    }
  }

  static class ApiError extends RuntimeException {

    final int status;
    final String code;

    ApiError(int status, String code, String message) {
      super(message);
      this.status = status;
      this.code = code;
    }
  }
}
