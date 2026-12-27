package com.niskora.identity;

import com.niskora.common.api.Problems;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A user that cannot be created or changed, with why. A refusal about the request's fields names
 * each field it breaks, under the code of a validation error; any other, such as a first user when
 * one exists, has a code of its own (ENG-82).
 */
final class UserRefusedException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final String code;

  @SuppressWarnings("serial") // An immutable list of records, never serialized in practice.
  private final List<Refusal> refusals;

  UserRefusedException(String code, String message) {
    super(message);
    this.code = code;
    this.refusals = List.of();
  }

  UserRefusedException(List<Refusal> refusals) {
    super(refusals.stream().map(Refusal::message).collect(Collectors.joining(" ")));
    this.code = Problems.VALIDATION_FAILED;
    this.refusals = List.copyOf(refusals);
  }

  /** Refuses with every rule the request's fields break at once, when they break any (ENG-82). */
  static void throwIfAny(List<Refusal> refusals) {
    if (!refusals.isEmpty()) {
      throw new UserRefusedException(refusals);
    }
  }

  String code() {
    return code;
  }

  List<Refusal> refusals() {
    return refusals;
  }
}
