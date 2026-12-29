package com.niskora.identity;

/**
 * A change asked for by an account that is disabled, such as one disabled by another user while its
 * own request was under way (PLT-20).
 */
final class CallerDisabledException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  CallerDisabledException() {
    super("The account that asks for this change is disabled.");
  }
}
