package com.niskora.common.web;

import java.util.concurrent.TimeUnit;
import org.springframework.scheduling.annotation.Scheduled;

/** Forgets the stored {@code Idempotency-Key}s whose 24 hours have passed (ENG-86), every hour. */
class IdempotencyKeyWorker {

  private final IdempotencyKeyRepository keys;

  IdempotencyKeyWorker(IdempotencyKeyRepository keys) {
    this.keys = keys;
  }

  @Scheduled(fixedDelay = 1, initialDelay = 1, timeUnit = TimeUnit.HOURS)
  void forgetExpired() {
    keys.deleteExpired();
  }
}
