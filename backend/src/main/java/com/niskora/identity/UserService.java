package com.niskora.identity;

import com.niskora.common.ChangedBy;
import com.niskora.common.ExpectedVersion;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates and changes users, with their password hashed by Argon2 (PLT-12). A change names the
 * version it is based on, and is refused when the account has moved past it (ENG-87).
 */
@Service
class UserService {

  /** The unique index that keeps two users from sharing a login name, whatever its case. */
  private static final String LOGIN_NAME_KEY = "users_login_name_key";

  private final UserRepository repository;
  private final PasswordEncoder passwordEncoder;
  private final LoginThrottle throttle;
  private final Clock clock;

  UserService(
      UserRepository repository,
      PasswordEncoder passwordEncoder,
      LoginThrottle throttle,
      Clock clock) {
    this.repository = repository;
    this.passwordEncoder = passwordEncoder;
    this.throttle = throttle;
    this.clock = clock;
  }

  /**
   * Creates the first user (PLT-18), and refuses once any user exists: the others are added by a
   * user on the Users screen. Two run at the same moment create one user, not two.
   */
  @Transactional
  UUID createFirstUser(String loginName, String fullName, String password) {
    repository.lockAgainstNewUsers();
    NewUser.checkFirst(repository.count());
    return create(loginName, fullName, password);
  }

  /** Creates a user, or refuses with every rule the new user breaks at once ({@link NewUser}). */
  @Transactional
  UUID create(String loginName, String fullName, String password) {
    NewUser newUser = new NewUser(loginName, fullName, new NewPassword(password));
    newUser.check(() -> repository.findByLoginName(newUser.loginName()).isPresent());
    User user =
        new User(
            UUID.randomUUID(),
            newUser.loginName(),
            newUser.fullName(),
            passwordEncoder.encode(newUser.password().text()),
            clock.instant());
    try {
      return repository.saveAndFlush(user).id();
    } catch (DataIntegrityViolationException failed) {
      // Another user took the login name since the check above.
      if (failed.getCause() instanceof ConstraintViolationException violation
          && LOGIN_NAME_KEY.equals(violation.getConstraintName())) {
        throw newUser.loginNameTakenException();
      }
      throw failed;
    }
  }

  /** Gives another user's account a new password ({@link User#resetPassword}). */
  @Transactional
  User resetPassword(UUID id, ExpectedVersion version, String password, UUID by) {
    User user = forChange(id);
    user.checkPasswordResetBy(by);
    checkVersion(user, version);
    new NewPassword(password).checkForReset();
    user.resetPassword(passwordEncoder.encode(password), by, now());
    return repository.saveAndFlush(user);
  }

  /**
   * Changes the logged-in user's own password (PLT-17), once they give their current one. A wrong
   * current password counts as a failed login of their login name, so guessing it is slowed down as
   * guessing at Login is (PLT-19).
   */
  @Transactional
  User changeOwnPassword(
      UUID id, ExpectedVersion version, String currentPassword, String newPassword, UUID by) {
    User user = forChange(id);
    user.checkPasswordChangeBy(by);
    checkVersion(user, version);
    Optional<Duration> wait = throttle.attempt(user.loginName());
    if (wait.isPresent()) {
      throw new SlowedDownException(wait.get());
    }
    boolean currentPasswordIsRight = passwordEncoder.matches(currentPassword, user.passwordHash());
    if (currentPasswordIsRight) {
      throttle.succeeded(user.loginName());
    }
    new NewPassword(newPassword).checkForChange(currentPasswordIsRight);
    user.changePassword(passwordEncoder.encode(newPassword), by, now());
    return repository.saveAndFlush(user);
  }

  /**
   * Disables another user's account ({@link User#disable}). The caller's row is locked with the
   * account's, so of two users disabling each other the second reads that it has been disabled.
   */
  @Transactional
  User disable(UUID id, ExpectedVersion version, UUID by) {
    // Neither user may be read before this, or the check would see them as they were then.
    List<User> locked = repository.findAllForChange(List.of(id, by));
    User user = withId(locked, id).orElseThrow(() -> new NoSuchUserException(id));
    User caller =
        withId(locked, by)
            .orElseThrow(() -> new IllegalStateException("The caller " + by + " has no account."));
    user.checkDisablingBy(caller);
    checkVersion(user, version);
    user.disable(caller, now());
    // Hibernate writes nothing for an unchanged user, so its version stays.
    return repository.saveAndFlush(user);
  }

  /** Enables a disabled account ({@link User#enable}). */
  @Transactional
  User enable(UUID id, ExpectedVersion version, UUID by) {
    User user = forChange(id);
    user.checkEnablingBy(by);
    checkVersion(user, version);
    user.enable(by, now());
    return repository.saveAndFlush(user);
  }

  /** The user to change, with their row locked until the change is saved. */
  private User forChange(UUID id) {
    return repository.findForChange(id).orElseThrow(() -> new NoSuchUserException(id));
  }

  private static Optional<User> withId(List<User> users, UUID id) {
    return users.stream().filter(user -> user.id().equals(id)).findFirst();
  }

  /** Refuses a change based on a version older than the account's, naming the latest change. */
  private void checkVersion(User user, ExpectedVersion version) {
    if (version.matches(user.version())) {
      return;
    }
    UUID changer = user.changedBy();
    ChangedBy changedBy =
        changer == null
            ? null
            : repository
                .findById(changer)
                .map(found -> new ChangedBy(found.id(), found.fullName()))
                .orElse(null);
    throw new VersionMismatchException(user.changedAt(), changedBy);
  }

  /** Now, to the microsecond PostgreSQL keeps, so a change answers what a later read does. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }

  /**
   * A password check refused for now, after too many wrong ones (PLT-19), with how long to wait.
   */
  static final class SlowedDownException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final Duration wait;

    SlowedDownException(Duration wait) {
      super("Too many wrong passwords; wait " + wait + ".");
      this.wait = wait;
    }

    Duration waitFor() {
      return wait;
    }
  }

  /** A change to a user that does not exist. */
  static final class NoSuchUserException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    NoSuchUserException(UUID id) {
      super("No user has the id " + id + ".");
    }
  }

  /**
   * A change based on a version the account has moved past (ENG-87), with when the latest change
   * was made and by whom, null for one no user made.
   */
  static final class VersionMismatchException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final Instant changedAt;

    @SuppressWarnings("serial") // A record of an id and a name, never serialized in practice.
    private final @Nullable ChangedBy changedBy;

    VersionMismatchException(Instant changedAt, @Nullable ChangedBy changedBy) {
      super("The account was changed since the version this change is based on.");
      this.changedAt = changedAt;
      this.changedBy = changedBy;
    }

    Instant changedAt() {
      return changedAt;
    }

    @Nullable ChangedBy changedBy() {
      return changedBy;
    }
  }
}
