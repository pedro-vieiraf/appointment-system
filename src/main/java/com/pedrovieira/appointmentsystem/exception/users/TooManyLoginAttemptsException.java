package com.pedrovieira.appointmentsystem.exception.users;

import lombok.Getter;

/** Thrown when a client address exceeds the failed login limit. */
@Getter
public class TooManyLoginAttemptsException extends RuntimeException {

  private final long retryAfterSeconds;

  /** Creates the exception with the time left until the next allowed attempt. */
  public TooManyLoginAttemptsException(long retryAfterSeconds) {
    super("Too many login attempts. Try again later.");
    this.retryAfterSeconds = retryAfterSeconds;
  }
}
