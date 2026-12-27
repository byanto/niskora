package com.niskora.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/** The rules for a password a user chooses, or is given. */
class NewPasswordTest {

  @Test
  void aPasswordOfEightCharactersIsLongEnough() {
    assertThat(new NewPassword("abcdefgh").refusals("password")).isEmpty();
  }

  @Test
  void aShorterPasswordIsRefusedUnderTheFieldItCameIn() {
    assertThat(new NewPassword("abcdefg").refusals("newPassword"))
        .containsExactly(
            new Refusal(
                "newPassword", "TOO_SHORT", "The password must be at least 8 characters long."));
  }

  @Test
  void aPasswordIsNeverPrinted() {
    NewPassword password = new NewPassword("correct horse battery");

    assertThat(password.toString()).doesNotContain("correct horse battery");
    assertThat(new NewUser("rina", "Rina Wulandari", password).toString())
        .doesNotContain("correct horse battery");
  }

  @Test
  void aWrongCurrentPasswordAndAShortNewOneAreRefusedAtOnce() {
    assertRefused(
        () -> new NewPassword("short").checkForChange(false),
        new Refusal("currentPassword", "WRONG_PASSWORD", "The current password is wrong."),
        new Refusal(
            "newPassword", "TOO_SHORT", "The password must be at least 8 characters long."));
  }

  @Test
  void aRightCurrentPasswordAndALongEnoughNewOneAreAccepted() {
    assertThatCode(() -> new NewPassword("abcdefgh").checkForChange(true))
        .doesNotThrowAnyException();
  }

  @Test
  void aRightCurrentPasswordDoesNotExcuseAShortNewOne() {
    assertRefused(
        () -> new NewPassword("short").checkForChange(true),
        new Refusal(
            "newPassword", "TOO_SHORT", "The password must be at least 8 characters long."));
  }

  @Test
  void aResetToAShortPasswordIsRefused() {
    assertRefused(
        () -> new NewPassword("short").checkForReset(),
        new Refusal("password", "TOO_SHORT", "The password must be at least 8 characters long."));
  }

  private static void assertRefused(ThrowingCallable check, Refusal... refusals) {
    assertThatThrownBy(check)
        .isInstanceOfSatisfying(
            UserRefusedException.class,
            refused -> assertThat(refused.refusals()).containsExactly(refusals));
  }
}
