package com.niskora.identity;

import java.util.ArrayList;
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

  /** Refuses a password too short to reset an account to (ENG-82). */
  void checkForReset() {
    UserRefusedException.throwIfAny(refusals("password"));
  }

  /**
   * Refuses a change of one's own password with every rule it breaks at once: a wrong current
   * password, or a new one too short (ENG-82).
   */
  void checkForChange(boolean currentPasswordIsRight) {
    List<Refusal> refusals = new ArrayList<>();
    if (!currentPasswordIsRight) {
      refusals.add(
          new Refusal("currentPassword", "WRONG_PASSWORD", "The current password is wrong."));
    }
    refusals.addAll(refusals("newPassword"));
    UserRefusedException.throwIfAny(refusals);
  }

  /** A record prints its fields, and this one must not. */
  @Override
  public String toString() {
    return "NewPassword[hidden]";
  }
}
