package com.niskora.identity;

import com.niskora.common.FieldProblem;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** A user about to be created, with their names stripped of the spaces around them. */
record NewUser(String loginName, String fullName, NewPassword password) {

  private static final String LOGIN_NAME = "loginName";

  NewUser {
    loginName = loginName.strip();
    fullName = fullName.strip();
  }

  /** Refuses the first user once any user exists (PLT-18). */
  static void checkFirst(long existingUsers) {
    if (existingUsers > 0) {
      throw new UserRefusedException(
          "FIRST_USER_EXISTS", "A user already exists, so this is not the first one.");
    }
  }

  /**
   * Refuses with every rule the new user breaks at once: a login name that is not one word or is
   * taken whatever its case, a blank full name, or a short password (ENG-82).
   *
   * <p>Whether the name is taken is asked only of a name of one word: the answer is a query, and a
   * name already refused may hold text the database cannot take.
   */
  void check(BooleanSupplier isLoginNameTaken) {
    List<Refusal> refusals = new ArrayList<>();
    if (loginName.isEmpty()) {
      refusals.add(
          new Refusal(LOGIN_NAME, FieldProblem.REQUIRED, "The login name must not be blank."));
    } else if (loginName.chars().anyMatch(Character::isWhitespace)) {
      refusals.add(new Refusal(LOGIN_NAME, "MUST_BE_ONE_WORD", "The login name must be one word."));
    } else if (isLoginNameTaken.getAsBoolean()) {
      refusals.add(loginNameTaken());
    }
    if (fullName.isEmpty()) {
      refusals.add(
          new Refusal("fullName", FieldProblem.REQUIRED, "The full name must not be blank."));
    }
    refusals.addAll(password.refusals("password"));
    UserRefusedException.throwIfAny(refusals);
  }

  /** The refusal of a login name that another user has. */
  UserRefusedException loginNameTakenException() {
    return new UserRefusedException(List.of(loginNameTaken()));
  }

  private Refusal loginNameTaken() {
    return new Refusal(
        LOGIN_NAME, "LOGIN_NAME_TAKEN", "The login name " + loginName + " is taken.");
  }
}
