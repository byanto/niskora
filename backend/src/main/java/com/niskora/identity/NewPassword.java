package com.niskora.identity;

import java.util.List;

/** A password a user chooses, or is given, before it is hashed. It is never printed. */
record NewPassword(String text) {

  /** The shortest password a user may have. */
  static final int SHORTEST = 8;

  /** The rules this password breaks, under the field it came in. */
  List<Refusal> refusals(String field) {
    if (text.length() >= SHORTEST) {
      return List.of();
    }
    return List.of(
        new Refusal(
            field, "TOO_SHORT", "The password must be at least " + SHORTEST + " characters long."));
  }

  /** A record prints its fields, and this one must not. */
  @Override
  public String toString() {
    return "NewPassword[hidden]";
  }
}
