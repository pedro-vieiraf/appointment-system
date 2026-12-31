package com.pedrovieira.appointmentsystem.service;

import com.pedrovieira.appointmentsystem.exception.users.TooManyLoginAttemptsException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Applies a shared fixed-window limit to failed logins per client address. */
@Service
public class LoginAttemptLimiter {

  private final JdbcTemplate jdbc;
  private final Clock clock;
  private final int limit;
  private final Duration window;

  /** Creates a database-backed login limiter. */
  public LoginAttemptLimiter(JdbcTemplate jdbc, Clock clock,
      @Value("${auth.login.rate-limit:10}") int limit,
      @Value("${auth.login.rate-window:PT15M}") Duration window) {
    if (limit < 1 || limit == Integer.MAX_VALUE || window.isNegative() || window.isZero()) {
      throw new IllegalArgumentException("Login rate limit and window must be positive.");
    }
    this.jdbc = jdbc;
    this.clock = clock;
    this.limit = limit;
    this.window = window;
  }

  /** Counts the attempt before the password check, so parallel guesses cannot pass the limit. */
  @Transactional(propagation = Propagation.REQUIRES_NEW,
      noRollbackFor = TooManyLoginAttemptsException.class)
  public void recordAttempt(String address) {
    OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);
    jdbc.query("""
        insert into login_attempt_limits (client_address, expires_at, attempt_count)
        values (?, ?, 1)
        on conflict (client_address) do update set
          attempt_count = case when login_attempt_limits.expires_at <= ?
            then 1 else least(login_attempt_limits.attempt_count, ?) + 1 end,
          expires_at = case when login_attempt_limits.expires_at <= ?
            then excluded.expires_at else login_attempt_limits.expires_at end
        returning attempt_count, expires_at
        """, row -> {
          if (row.next() && row.getInt("attempt_count") > limit) {
            Duration remaining = Duration.between(
                now, row.getObject("expires_at", OffsetDateTime.class));
            throw new TooManyLoginAttemptsException(
                remaining.toSeconds() + (remaining.getNano() == 0 ? 0 : 1));
          }
          return null;
        }, address, now.plus(window), now, limit, now);
  }

  /** Discounts only this login: a full reset would let one valid account hide failed guesses. */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void discountSuccess(String address) {
    jdbc.update("update login_attempt_limits set attempt_count = greatest(attempt_count - 1, 0)"
        + " where client_address = ?", address);
  }

  /** Removes expired counters. */
  public void deleteExpired(Instant now) {
    jdbc.update("delete from login_attempt_limits where expires_at <= ?",
        now.atOffset(ZoneOffset.UTC));
  }
}
