package com.niskora.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/** The rules for changing an account (PLT-16, PLT-17, PLT-20). */
class UserTest {

  private static final Instant CREATED = Instant.parse("2026-03-02T01:00:00Z");
  private static final Instant LATER = CREATED.plus(Duration.ofHours(1));
  private static final Instant LATEST = LATER.plus(Duration.ofHours(1));
  private static final UUID ANOTHER = UUID.randomUUID();

  private final User user =
      new User(UUID.randomUUID(), "rina", "Rina Wulandari", "the old hash", CREATED);
  private final User another = new User(ANOTHER, "bayu", "Bayu Santoso", "a hash", CREATED);

  @Test
  void nobodyResetsTheirOwnPassword() {
    assertRefused(
        () -> user.checkPasswordResetBy(user.id()),
        "CANNOT_RESET_OWN_PASSWORD",
        "A user changes their own password, giving the current one.");

    assertThatCode(() -> user.checkPasswordResetBy(ANOTHER)).doesNotThrowAnyException();
  }

  @Test
  void aUserChangesOnlyTheirOwnPassword() {
    assertRefused(
        () -> user.checkPasswordChangeBy(ANOTHER),
        "CAN_ONLY_CHANGE_OWN_PASSWORD",
        "A user changes only their own password; another user's is reset.");

    assertThatCode(() -> user.checkPasswordChangeBy(user.id())).doesNotThrowAnyException();
  }

  @Test
  void nobodyDisablesTheirOwnAccount() {
    assertRefused(
        () -> user.checkDisablingBy(user),
        "CANNOT_DISABLE_OWN_ACCOUNT",
        "Nobody can disable their own account.");

    assertThatCode(() -> user.checkDisablingBy(another)).doesNotThrowAnyException();
  }

  @Test
  void aDisabledUserDisablesNobody() {
    another.disable(user, LATER);

    assertThatThrownBy(() -> user.checkDisablingBy(another))
        .isInstanceOf(CallerDisabledException.class);
    assertThatThrownBy(() -> user.disable(another, LATEST))
        .isInstanceOf(CallerDisabledException.class);

    assertThat(user.isDisabled()).isFalse();
    assertThat(user.changedBy()).isNull();
    assertThat(user.changedAt()).isEqualTo(CREATED);
  }

  @Test
  void disablingYourOwnAccountIsRefusedAsThatEvenOnceDisabled() {
    user.disable(another, LATER);

    assertRefused(() -> user.checkDisablingBy(user), "CANNOT_DISABLE_OWN_ACCOUNT");
    assertRefused(() -> user.disable(user, LATEST), "CANNOT_DISABLE_OWN_ACCOUNT");
  }

  @Test
  void disablingRecordsWhoDidItAndWhen() {
    user.disable(another, LATER);

    assertThat(user.isDisabled()).isTrue();
    assertThat(user.changedBy()).isEqualTo(ANOTHER);
    assertThat(user.changedAt()).isEqualTo(LATER);
  }

  @Test
  void disablingADisabledAccountKeepsWhoDisabledItAndWhen() {
    user.disable(another, LATER);

    User third = new User(UUID.randomUUID(), "sari", "Sari Dewi", "a hash", CREATED);
    user.disable(third, LATEST);

    assertThat(user.isDisabled()).isTrue();
    assertThat(user.changedBy()).isEqualTo(ANOTHER);
    assertThat(user.changedAt()).isEqualTo(LATER);
    assertThat(user.sessionVersion()).isEqualTo(1);
  }

  @Test
  void disablingAnEnabledAccountRaisesTheSessionVersion() {
    assertThat(user.sessionVersion()).isZero();

    user.disable(another, LATER);

    assertThat(user.sessionVersion()).isEqualTo(1);

    user.enable(ANOTHER, LATEST);

    assertThat(user.sessionVersion()).isEqualTo(1);

    user.disable(another, LATEST.plus(Duration.ofHours(1)));

    assertThat(user.sessionVersion()).isEqualTo(2);
  }

  @Test
  void enablingRecordsWhoDidItAndWhen() {
    UUID enabler = UUID.randomUUID();
    user.disable(another, LATER);

    user.enable(enabler, LATEST);

    assertThat(user.isDisabled()).isFalse();
    assertThat(user.changedBy()).isEqualTo(enabler);
    assertThat(user.changedAt()).isEqualTo(LATEST);
  }

  @Test
  void enablingAnEnabledAccountKeepsWhoChangedItAndWhen() {
    UUID enabler = UUID.randomUUID();
    user.disable(another, LATER);
    user.enable(enabler, LATEST);

    user.enable(UUID.randomUUID(), LATEST.plus(Duration.ofHours(1)));

    assertThat(user.isDisabled()).isFalse();
    assertThat(user.changedBy()).isEqualTo(enabler);
    assertThat(user.changedAt()).isEqualTo(LATEST);
  }

  @Test
  void aDisabledUserNeverEnablesTheirOwnAccount() {
    user.disable(another, LATER);

    assertThatThrownBy(() -> user.checkEnablingBy(user.id()))
        .isInstanceOf(CallerDisabledException.class);
    assertThatThrownBy(() -> user.enable(user.id(), LATEST))
        .isInstanceOf(CallerDisabledException.class);

    assertThat(user.isDisabled()).isTrue();
    assertThat(user.changedBy()).isEqualTo(ANOTHER);
    assertThat(user.changedAt()).isEqualTo(LATER);

    assertThatCode(() -> user.checkEnablingBy(ANOTHER)).doesNotThrowAnyException();
  }

  @Test
  void enablingYourOwnEnabledAccountChangesNothing() {
    assertThatCode(() -> user.enable(user.id(), LATER)).doesNotThrowAnyException();

    assertThat(user.isDisabled()).isFalse();
    assertThat(user.changedBy()).isNull();
    assertThat(user.changedAt()).isEqualTo(CREATED);
  }

  @Test
  void aNewPasswordRecordsWhoSetItAndWhen() {
    user.resetPassword("a reset hash", ANOTHER, LATER);

    assertThat(user.passwordHash()).isEqualTo("a reset hash");
    assertThat(user.changedBy()).isEqualTo(ANOTHER);
    assertThat(user.changedAt()).isEqualTo(LATER);

    user.changePassword("a chosen hash", user.id(), LATEST);

    assertThat(user.passwordHash()).isEqualTo("a chosen hash");
    assertThat(user.changedBy()).isEqualTo(user.id());
    assertThat(user.changedAt()).isEqualTo(LATEST);
  }

  @Test
  void aNewPasswordKeepsTheSessionVersion() {
    user.disable(another, LATER);
    user.enable(ANOTHER, LATEST);

    user.resetPassword("a reset hash", ANOTHER, LATEST);

    assertThat(user.sessionVersion()).isEqualTo(1);

    user.changePassword("a chosen hash", user.id(), LATEST);

    assertThat(user.sessionVersion()).isEqualTo(1);
  }

  @Test
  void aRefusedChangeLeavesTheAccountAsItWas() {
    assertRefused(
        () -> user.resetPassword("a new hash", user.id(), LATER), "CANNOT_RESET_OWN_PASSWORD");
    assertRefused(() -> user.disable(user, LATER), "CANNOT_DISABLE_OWN_ACCOUNT");
    assertRefused(
        () -> user.changePassword("a new hash", ANOTHER, LATER), "CAN_ONLY_CHANGE_OWN_PASSWORD");

    assertThat(user.passwordHash()).isEqualTo("the old hash");
    assertThat(user.isDisabled()).isFalse();
    assertThat(user.changedBy()).isNull();
    assertThat(user.changedAt()).isEqualTo(CREATED);
    assertThat(user.sessionVersion()).isZero();
  }

  private static void assertRefused(ThrowingCallable change, String code) {
    assertThatThrownBy(change)
        .isInstanceOfSatisfying(
            UserRefusedException.class, refused -> assertThat(refused.code()).isEqualTo(code));
  }

  private static void assertRefused(ThrowingCallable change, String code, String message) {
    assertRefused(change, code);
    assertThatThrownBy(change).hasMessage(message);
  }
}
