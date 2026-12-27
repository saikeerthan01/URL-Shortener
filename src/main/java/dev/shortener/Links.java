package dev.shortener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.*;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.dao.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class Links {
  final JdbcTemplate db;
  final BCryptPasswordEncoder bcrypt;
  final JwtEncoder jwt;
  final StringRedisTemplate redis;
  final ObjectMapper json;
  final SecretKeySpec key;
  final SecureRandom rng = new SecureRandom();
  final Cache<String, AtomicInteger> rates =
      Caffeine.newBuilder().maximumSize(50000).expireAfterWrite(Duration.ofMinutes(1)).build();
  final ExecutorService events =
      new ThreadPoolExecutor(
          1,
          3,
          30,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(1000),
          Thread.ofPlatform().daemon().factory(),
          new ThreadPoolExecutor.CallerRunsPolicy());

  public Links(
      JdbcTemplate db,
      BCryptPasswordEncoder bcrypt,
      JwtEncoder jwt,
      StringRedisTemplate redis,
      ObjectMapper json,
      SecretKeySpec key) {
    this.db = db;
    this.bcrypt = bcrypt;
    this.jwt = jwt;
    this.redis = redis;
    this.json = json;
    this.key = key;
  }

  static String clean(String s) {
    return s == null ? "" : s.strip();
  }

  static ResponseStatusException error(int n, String s) {
    return new ResponseStatusException(HttpStatus.valueOf(n), s);
  }

  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<?> failure(ResponseStatusException e) {
    return ResponseEntity.status(e.getStatusCode()).body(Map.of("error", e.getReason()));
  }

  String ip(HttpServletRequest r) {
    String x = clean(r.getHeader("X-Forwarded-For"));
    return "true".equals(System.getenv("TRUST_PROXY")) && !x.isBlank()
        ? x.substring(x.lastIndexOf(',') + 1).trim()
        : r.getRemoteAddr();
  }

  void limit(String id, int n) {
    if (rates.get(id, k -> new AtomicInteger()).incrementAndGet() > n)
      throw error(429, "Too many requests. Retry in a minute.");
  }

  @GetMapping("/api/health")
  public Map<String, String> health() {
    db.queryForObject("select 1", Integer.class);
    return Map.of("status", "ok");
  }

  record Login(String email, String password) {}

  @PostMapping({"/api/login", "/api/register"})
  public Map<String, String> auth(@RequestBody Login input, HttpServletRequest req) {
    limit("auth" + ip(req), 20);
    String mail = clean(input.email()).toLowerCase(Locale.ROOT), pw = input.password();
    if (mail.length() > 254
        || !mail.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")
        || pw == null
        || pw.length() < 8
        || pw.getBytes(StandardCharsets.UTF_8).length > 72)
      throw error(400, "Use a valid email and a password of 8 characters to 72 bytes.");
    if (req.getRequestURI().equals("/api/register")) {
      if ("true".equals(System.getenv("CLOSE_SIGNUPS"))) throw error(403, "Registration closed");
      try {
        db.update("insert into accounts(email,secret) values(?,?)", mail, bcrypt.encode(pw));
      } catch (DuplicateKeyException e) {
        throw error(409, "Email already registered");
      }
    }
    var rows = db.queryForList("select * from accounts where email=?", mail);
    if (rows.isEmpty() || !bcrypt.matches(pw, (String) rows.getFirst().get("secret")))
      throw error(401, "Invalid credentials");
    var now = Instant.now();
    var claims =
        JwtClaimsSet.builder()
            .subject(rows.getFirst().get("id").toString())
            .issuedAt(now)
            .expiresAt(now.plusSeconds(28800))
            .build();
    return Map.of(
        "token",
        jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
            .getTokenValue(),
        "email",
        mail);
  }

  long owner(Jwt j) {
    return Long.parseLong(j.getSubject());
  }

  record Input(String destination, String alias, Long expires, String password, Boolean enabled) {}

  record Target(String destination, Long expires, boolean enabled, String hash) {}

  String code() {
    String alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    var b = new StringBuilder();
    for (int i = 0; i < 7; i++) b.append(alphabet.charAt(rng.nextInt(62)));
    return b.toString();
  }

  void check(Input i) {
    try {
      URI u = URI.create(i.destination());
      if (u.getHost() == null
          || u.getUserInfo() != null
          || !Set.of("http", "https").contains(u.getScheme())
          || i.destination().length() > 2048) throw new IllegalArgumentException();
    } catch (Exception e) {
      throw error(400, "Enter an absolute http:// or https:// URL without credentials.");
    }
    if (i.expires() != null && i.expires() <= System.currentTimeMillis())
      throw error(400, "Choose a future expiration or clear it.");
    if (i.password() != null && i.password().getBytes(StandardCharsets.UTF_8).length > 72)
      throw error(400, "Password too long");
  }

  @GetMapping("/api/links")
  public List<Map<String, Object>> list(@AuthenticationPrincipal Jwt j) {
    return db.queryForList(
        """
select l.code,l.destination,l.expires,l.enabled,l.created,
(l.password_hash is not null) as locked,(select count(*) from visits v where v.code=l.code) as clicks
from links l where owner=? order by created desc
""",
        owner(j));
  }

  @PostMapping("/api/links")
  public Map<String, String> create(@AuthenticationPrincipal Jwt j, @RequestBody Input i) {
    long user = owner(j);
    limit("create" + user, 60);
    check(i);
    String alias = clean(i.alias());
    if (!alias.isEmpty() && !alias.matches("[A-Za-z0-9_-]{3,40}"))
      throw error(400, "Use 3–40 letters, numbers, underscores or hyphens.");
    if (alias.isEmpty() && clean(i.password()).isEmpty() && i.expires() == null) {
      var same =
          db.queryForList(
              "select code from links where owner=? and destination=? and enabled and expires is"
                  + " null and password_hash is null",
              String.class,
              user,
              i.destination());
      if (!same.isEmpty()) return Map.of("code", same.getFirst());
    }
    String hash = clean(i.password()).isEmpty() ? null : bcrypt.encode(clean(i.password()));
    for (int k = 0; k < 5; k++) {
      String c = alias.isEmpty() ? code() : alias;
      try {
        db.update(
            "insert into links(code,owner,destination,expires,enabled,password_hash,created)"
                + " values(?,?,?,?,true,?,?)",
            c,
            user,
            i.destination(),
            i.expires(),
            hash,
            System.currentTimeMillis());
        return Map.of("code", c);
      } catch (DuplicateKeyException e) {
        if (!alias.isEmpty()) throw error(409, "Alias already taken");
      }
    }
    throw error(503, "Retry creation");
  }

  void invalidate(String c) {
    if (System.getenv("REDIS_URL") != null)
      try {
        redis.delete("short:v1:" + c);
      } catch (DataAccessException ignored) {
      }
  }

  @PutMapping("/api/links/{c}")
  public void edit(@AuthenticationPrincipal Jwt j, @PathVariable String c, @RequestBody Input i) {
    limit("edit" + owner(j), 60);
    check(i);
    if (db.update(
            "update links set destination=?,expires=?,enabled=? where code=? and owner=?",
            i.destination(),
            i.expires(),
            !Boolean.FALSE.equals(i.enabled()),
            c,
            owner(j))
        == 0) throw error(404, "Missing link");
    invalidate(c);
  }

  @DeleteMapping("/api/links/{c}")
  public void delete(@AuthenticationPrincipal Jwt j, @PathVariable String c) {
    if (db.update("delete from links where code=? and owner=?", c, owner(j)) == 0)
      throw error(404, "Missing link");
    invalidate(c);
  }

  Target resolve(String c) {
    if (!c.matches("[A-Za-z0-9_-]{3,40}")) throw error(404, "Missing link");
    String k = "short:v1:" + c;
    boolean cache = System.getenv("REDIS_URL") != null;
    if (cache)
      try {
        String v = redis.opsForValue().get(k);
        if (v != null) return json.readValue(v, Target.class);
      } catch (Exception ignored) {
      }
    var rows =
        db.query(
            "select * from links where code=?",
            (r, n) ->
                new Target(
                    r.getString("destination"),
                    r.getObject("expires", Long.class),
                    r.getBoolean("enabled"),
                    r.getString("password_hash")),
            c);
    if (rows.isEmpty()) throw error(404, "Missing link");
    var t = rows.getFirst();
    if (cache && t.hash() == null)
      try {
        redis.opsForValue().set(k, json.writeValueAsString(t), Duration.ofSeconds(30));
      } catch (Exception ignored) {
      }
    return t;
  }

  @RequestMapping(
      value = "/s/{c}",
      method = {RequestMethod.GET, RequestMethod.POST})
  public ResponseEntity<?> redirect(@PathVariable String c, HttpServletRequest req)
      throws Exception {
    limit("go" + ip(req), 600);
    var t = resolve(c);
    if (!t.enabled() || t.expires() != null && t.expires() <= System.currentTimeMillis())
      throw error(410, "This link is unavailable.");
    if (t.hash() != null) {
      if (!req.getMethod().equals("POST"))
        return ResponseEntity.ok()
            .contentType(MediaType.TEXT_HTML)
            .body(
                """
<!doctype html><meta name="viewport" content="width=device-width"><title>Protected link</title>
<main style="font:18px system-ui;margin:12% auto;max-width:340px"><h2>Protected link</h2>
<form method="post"><input type="password" name="password" required placeholder="Link password">
<button>Continue</button></form></main>\
""");
      limit("unlock" + ip(req), 15);
      if (!bcrypt.matches(clean(req.getParameter("password")), t.hash()))
        throw error(403, "Incorrect password");
    }
    if (!req.getMethod().equals("HEAD")) track(c, req);
    return ResponseEntity.status(303)
        .cacheControl(CacheControl.noStore())
        .location(URI.create(t.destination()))
        .build();
  }

  void track(String c, HttpServletRequest req) throws Exception {
    String agent = clean(req.getHeader("User-Agent"));
    String browser =
        agent.contains("Edg/")
            ? "Edge"
            : agent.contains("Firefox")
                ? "Firefox"
                : agent.contains("Chrome")
                    ? "Chrome"
                    : agent.contains("Safari") ? "Safari" : "Other";
    String device =
        agent.matches(".*(Mobile|Android|iPhone|iPad).*") ? "Mobile" : "Desktop / other";
    String ref = "Direct";
    try {
      String h = URI.create(req.getHeader("Referer")).getHost();
      if (h != null && h.length() <= 255) ref = h;
    } catch (Exception ignored) {
    }
    String source = ref;
    String geo =
        "true".equals(System.getenv("TRUST_COUNTRY")) ? clean(req.getHeader("CF-IPCountry")) : "";
    String country = geo.matches("[A-Z]{2}") ? geo : "Unknown";
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(key);
    String visitor =
        HexFormat.of()
            .formatHex(
                mac.doFinal(
                    ("visitor|" + c + "|" + ip(req) + "|" + agent)
                        .getBytes(StandardCharsets.UTF_8)));
    long now = System.currentTimeMillis();
    events.execute(
        () -> {
          try {
            db.update(
                "insert into visits(code,visited,visitor,browser,device,source,country)"
                    + " values(?,?,?,?,?,?,?)",
                c,
                now,
                visitor,
                browser,
                device,
                source,
                country);
          } catch (DataAccessException e) {
            System.err.println("Visit could not be saved");
          }
        });
  }

  @GetMapping("/api/links/{c}/stats")
  public Map<String, Object> stats(
      @AuthenticationPrincipal Jwt j,
      @PathVariable String c,
      @RequestParam(defaultValue = "7") int days) {
    if (days < 1 || days > 365) throw error(400, "Use 1–365 days");
    if (db.queryForList("select code from links where owner=? and code=?", owner(j), c).isEmpty())
      throw error(404, "Missing link");
    long start = (LocalDate.now(ZoneOffset.UTC).toEpochDay() - days + 1) * 86400000L;
    var data =
        db.queryForMap(
            "select count(*) as total,count(distinct visitor) as visitors from visits where code=?"
                + " and visited>=?",
            c,
            start);
    for (String group :
        List.of("browser", "device", "source", "country", "floor(visited / 86400000.0)")) {
      data.put(
          group.startsWith("floor") ? "daily" : group,
          db.queryForList(
              "select "
                  + group
                  + " as label,count(*) as hits from visits where code=? and visited>=? group by 1"
                  + " order by 2 desc",
              c,
              start));
    }
    return data;
  }
}
