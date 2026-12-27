package com.niskora.identity;

import static org.assertj.core.api.Assertions.assertThat;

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
}
