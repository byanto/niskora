package com.niskora.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** The rules for a new user (PLT-16, PLT-18). */
class NewUserTest {

  private static final NewPassword PASSWORD = new NewPassword("correct horse battery");

  @Test
  void namesAreKeptWithoutTheSpacesAroundThem() {
    NewUser user = new NewUser(" rina ", " Rina Wulandari ", PASSWORD);

    assertThat(user.loginName()).isEqualTo("rina");
    assertThat(user.fullName()).isEqualTo("Rina Wulandari");
  }

  @Test
  void aBlankLoginNameIsRefused() {
    assertRefused(
        new NewUser(" ", "Rina Wulandari", PASSWORD),
        () -> false,
        new Refusal("loginName", "REQUIRED", "The login name must not be blank."));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("loginNamesOfTwoWords")
  void aLoginNameOfTwoWordsIsRefused(String between, String loginName) {
    assertRefused(
        new NewUser(loginName, "Rina Wulandari", PASSWORD),
        () -> false,
        new Refusal("loginName", "MUST_BE_ONE_WORD", "The login name must be one word."));
  }

  static Stream<Arguments> loginNamesOfTwoWords() {
    return Stream.of(
        arguments("a space between", "rina wulandari"),
        arguments("a tab between", "rina\twulandari"),
        arguments("a line break between", "rina\nwulandari"));
  }

  @Test
  void aTakenLoginNameIsRefused() {
    NewUser user = new NewUser("rina", "Rina Wulandari", PASSWORD);
    Refusal taken = new Refusal("loginName", "LOGIN_NAME_TAKEN", "The login name rina is taken.");

    assertRefused(user, () -> true, taken);
    assertThat(user.loginNameTakenException().refusals()).containsExactly(taken);
  }

  @Test
  void aLoginNameThatIsNotOneWordIsNotAlsoCalledTaken() {
    assertRefused(
        new NewUser("rina wulandari", "Rina Wulandari", PASSWORD),
        () -> true,
        new Refusal("loginName", "MUST_BE_ONE_WORD", "The login name must be one word."));
  }

  @Test
  void onlyALoginNameOfOneWordIsLookedUp() {
    AtomicBoolean asked = new AtomicBoolean();
    BooleanSupplier isLoginNameTaken =
        () -> {
          asked.set(true);
          return false;
        };

    for (String loginName : new String[] {" ", "rina wulandari"}) {
      NewUser user = new NewUser(loginName, "Rina Wulandari", PASSWORD);

      assertThatThrownBy(() -> user.check(isLoginNameTaken))
          .isInstanceOf(UserRefusedException.class);
    }

    assertThat(asked).isFalse();
  }

  @Test
  void aBlankFullNameIsRefused() {
    assertRefused(
        new NewUser("rina", " ", PASSWORD),
        () -> false,
        new Refusal("fullName", "REQUIRED", "The full name must not be blank."));
  }

  @Test
  void everyBrokenRuleIsRefusedAtOnce() {
    assertRefused(
        new NewUser(" ", " ", new NewPassword("short")),
        () -> false,
        new Refusal("loginName", "REQUIRED", "The login name must not be blank."),
        new Refusal("fullName", "REQUIRED", "The full name must not be blank."),
        new Refusal("password", "TOO_SHORT", "The password must be at least 8 characters long."));
  }

  @Test
  void aUserThatBreaksNoRuleIsAccepted() {
    NewUser user = new NewUser("rina", "Rina Wulandari", PASSWORD);

    assertThatCode(() -> user.check(() -> false)).doesNotThrowAnyException();
  }

  @Test
  void onlyTheFirstUserIsTheFirst() {
    assertThatCode(() -> NewUser.checkFirst(0)).doesNotThrowAnyException();

    assertThatThrownBy(() -> NewUser.checkFirst(1))
        .isInstanceOfSatisfying(
            UserRefusedException.class,
            refused -> assertThat(refused.code()).isEqualTo("FIRST_USER_EXISTS"))
        .hasMessage("A user already exists, so this is not the first one.");
  }

  private static void assertRefused(
      NewUser user, BooleanSupplier isLoginNameTaken, Refusal... refusals) {
    assertThatThrownBy(() -> user.check(isLoginNameTaken))
        .isInstanceOfSatisfying(
            UserRefusedException.class,
            refused -> assertThat(refused.refusals()).containsExactly(refusals));
  }
}
