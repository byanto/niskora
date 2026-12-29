package com.niskora.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A user: one person with one account, never shared (PLT-14). They log in with their login name,
 * which is unique whatever its case, and the app shows their full name.
 *
 * <p>An account is never deleted, so everything it did keeps its name; it is disabled instead
 * (PLT-20). Each change raises its version (ENG-87) and records who made it and when (FE-81).
 */
@Entity
@Table(schema = "identity", name = "users")
class User {

  @Id private UUID id;

  @Column(name = "login_name")
  private String loginName;

  @Column(name = "full_name")
  private String fullName;

  /** The Argon2 hash of the password, prefixed with the encoder's id (PLT-12). */
  @Column(name = "password_hash")
  private String passwordHash;

  @Column(name = "created_at")
  private Instant createdAt;

  /** Raised by Hibernate on every change, which a change's If-Match must name (ENG-87). */
  @Version private long version;

  @Column(name = "is_disabled")
  private boolean disabled;

  /** Raised when an enabled account is disabled, so its sessions stay ended (PLT-20). */
  @Column(name = "session_version")
  private long sessionVersion;

  /** When the latest change was made: when the account was created, until it is changed. */
  @Column(name = "changed_at")
  private Instant changedAt;

  /** Who made the latest change; null until a user changes the account. */
  @Column(name = "changed_by")
  private @Nullable UUID changedBy;

  User(UUID id, String loginName, String fullName, String passwordHash, Instant createdAt) {
    this.id = id;
    this.loginName = loginName;
    this.fullName = fullName;
    this.passwordHash = passwordHash;
    this.createdAt = createdAt;
    this.changedAt = createdAt;
  }

  /** For Hibernate, which sets the fields itself. */
  @SuppressWarnings("NullAway.Init")
  protected User() {}

  UUID id() {
    return id;
  }

  String loginName() {
    return loginName;
  }

  String fullName() {
    return fullName;
  }

  String passwordHash() {
    return passwordHash;
  }

  Instant createdAt() {
    return createdAt;
  }

  long version() {
    return version;
  }

  boolean isDisabled() {
    return disabled;
  }

  long sessionVersion() {
    return sessionVersion;
  }

  Instant changedAt() {
    return changedAt;
  }

  @Nullable UUID changedBy() {
    return changedBy;
  }

  /** Refuses a user resetting their own password: changing it asks for the current one (PLT-17). */
  void checkPasswordResetBy(UUID by) {
    if (id.equals(by)) {
      throw new UserRefusedException(
          "CANNOT_RESET_OWN_PASSWORD",
          "A user changes their own password, giving the current one.");
    }
  }

  /** Refuses a user changing another user's password, which is reset instead (PLT-16). */
  void checkPasswordChangeBy(UUID by) {
    if (!id.equals(by)) {
      throw new UserRefusedException(
          "CAN_ONLY_CHANGE_OWN_PASSWORD",
          "A user changes only their own password; another user's is reset.");
    }
  }

  /**
   * Refuses a user disabling their own account, and then a user whose own account is disabled, so
   * at least one account can always log in (PLT-20). The second holds only when {@code by} is read
   * with its row locked: otherwise another user may be disabling them at the same moment.
   */
  void checkDisablingBy(User by) {
    if (id.equals(by.id())) {
      throw new UserRefusedException(
          "CANNOT_DISABLE_OWN_ACCOUNT", "Nobody can disable their own account.");
    }
    if (by.isDisabled()) {
      throw new CallerDisabledException();
    }
  }

  /** Gives the account a new password that another user set (PLT-16). */
  void resetPassword(String newHash, UUID by, Instant at) {
    checkPasswordResetBy(by);
    passwordHash = newHash;
    changed(by, at);
  }

  /** Gives the account the new password its own user chose (PLT-17). */
  void changePassword(String newHash, UUID by, Instant at) {
    checkPasswordChangeBy(by);
    passwordHash = newHash;
    changed(by, at);
  }

  /**
   * Disables the account (PLT-20): it cannot log in, and its open sessions end at once, on their
   * next request, and stay ended once it is enabled again. An account already disabled is left as
   * it is. Refused as {@link #checkDisablingBy} says.
   */
  void disable(User by, Instant at) {
    checkDisablingBy(by);
    if (!disabled) {
      disabled = true;
      sessionVersion++;
      changed(by.id(), at);
    }
  }

  /**
   * Refuses a disabled user enabling their own account, which would undo another user's disable
   * (PLT-20). It holds only when this account is read with its row locked: otherwise another user
   * may be disabling it at the same moment.
   */
  void checkEnablingBy(UUID by) {
    if (disabled && id.equals(by)) {
      throw new CallerDisabledException();
    }
  }

  /**
   * Enables a disabled account, so it can log in again (PLT-16). Its sessions from before the
   * disable stay ended. An account already enabled is left as it is. Refused as {@link
   * #checkEnablingBy} says.
   */
  void enable(UUID by, Instant at) {
    checkEnablingBy(by);
    if (disabled) {
      disabled = false;
      changed(by, at);
    }
  }

  private void changed(UUID by, Instant at) {
    changedBy = by;
    changedAt = at;
  }
}
