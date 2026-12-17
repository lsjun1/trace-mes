package dev.tracemes;

import static dev.tracemes.Support.*;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
class Auth extends OncePerRequestFilter {

  final JdbcTemplate db;
  final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
  final ConcurrentHashMap<String, List<Long>> attempts = new ConcurrentHashMap<>();

  @Value("${trace.api-key}")
  String apiKey;

  Auth(JdbcTemplate db) {
    this.db = db;
  }

  Map<String, Object> login(Map<String, Object> input, String address) {
    String name = str(input, "username");
    String password = str(input, "password");
    require(
      name.length() <= 60 && password.length() <= 200,
      400,
      "INPUT",
      "입력 길이를 확인하세요."
    );
    var recent = attempts.computeIfAbsent(address, k ->
      Collections.synchronizedList(new ArrayList<>())
    );
    synchronized (recent) {
      long now = System.currentTimeMillis();
      recent.removeIf(t -> now - t > 60000);
      require(recent.size() < 15, 429, "RATE_LIMIT", "잠시 후 다시 로그인해 주세요.");
      recent.add(now);
    }
    var rows = db.queryForList("select * from app_user where username=?", name);
    require(
      !rows.isEmpty() && passwords.matches(password, rows.get(0).get("password_hash").toString()),
      401,
      "LOGIN_FAILED",
      "계정 또는 비밀번호가 올바르지 않습니다."
    );
    var u = rows.get(0);
    String token = id() + id();
    db.update(
      "insert into auth_session values(?,?,?)",
      sha(token),
      u.get("id"),
      Timestamp.from(Instant.now().plusSeconds(3600))
    );
    return Map.of(
      "token",
      token,
      "user",
      Map.of("id", u.get("id"), "name", u.get("display_name"), "role", u.get("role")),
      "expiresIn",
      3600
    );
  }

  @Override
  protected void doFilterInternal(
    HttpServletRequest req,
    HttpServletResponse res,
    FilterChain chain
  ) throws ServletException, IOException {
    res.setHeader("X-Content-Type-Options", "nosniff");
    res.setHeader("X-Frame-Options", "DENY");
    res.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
    String path = req.getRequestURI();
    if (!path.startsWith("/api/")) {
      chain.doFilter(req, res);
      return;
    }
    res.setHeader("Cache-Control", "no-store");
    try {
      require(req.getContentLengthLong() <= 1048576, 413, "TOO_LARGE", "요청 크기가 너무 큽니다.");
      if (path.equals("/api/health") || path.equals("/api/auth/login")) {
        chain.doFilter(req, res);
        return;
      }
      if (path.equals("/api/machine-events")) {
        String key = Optional.ofNullable(req.getHeader("X-API-KEY")).orElse("");
        require(
          !apiKey.isBlank() &&
            MessageDigest.isEqual(
              key.getBytes(StandardCharsets.UTF_8),
              apiKey.getBytes(StandardCharsets.UTF_8)
            ),
          401,
          "API_KEY",
          "설비 API 키가 올바르지 않습니다."
        );
        req.setAttribute("actor", new Actor("SIMULATOR", "설비 시뮬레이터", "MACHINE"));
        chain.doFilter(req, res);
        return;
      }
      String bearer = Optional.ofNullable(req.getHeader("Authorization")).orElse("");
      require(bearer.startsWith("Bearer "), 401, "UNAUTHORIZED", "로그인이 필요합니다.");
      var rows = db.queryForList(
        "select u.id,u.display_name,u.role" +
          " from auth_session s join app_user u on s.user_id=u.id" +
          " where s.token_hash=? and s.expires_at>current_timestamp",
        sha(bearer.substring(7))
      );
      require(
        !rows.isEmpty(),
        401,
        "SESSION_EXPIRED",
        "세션이 만료되었습니다. 다시 로그인해 주세요."
      );
      var u = rows.get(0);
      req.setAttribute(
        "actor",
        new Actor(
          u.get("id").toString(),
          u.get("display_name").toString(),
          u.get("role").toString()
        )
      );
      chain.doFilter(req, res);
    } catch (ApiError e) {
      res.setStatus(e.status);
      res.setContentType("application/json;charset=UTF-8");
      res.getWriter().write(json(Map.of("code", e.code, "message", e.getMessage())));
    }
  }
}
