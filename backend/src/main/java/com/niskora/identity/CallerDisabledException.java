package com.niskora.identity;

/**
 * A change asked for by a disabled user, such as one whom another user disabled while their own
 * request was under way (PLT-20).
 */
final class CallerDisabledException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  CallerDisabledException() {
    super("The user who asks for this change is disabled.");
  }
}
