package com.niskora.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.niskora.DatabaseTest;
import com.niskora.common.ExpectedVersion;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The user use cases and their locks, against the real database (ENG-33): users created at the same
 * moment, the refusal of a change that a disabled user asks for, and the order in which users are
 * locked for a change.
 *
 * <p>Hashing the password takes a while between the checks and the insert of a creation, so without
 * a guard two creations at the same moment would both get through. For a taken login name the guard
 * is the unique index, so that test holds both at the hashing, which makes sure both pass the check
 * first. The annotations match {@code FirstUserCommandTest}, so both share one context.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@DatabaseTest
class UserServiceTest {

  private static final String PASSWORD = "correct horse battery";

  @Autowired UserService users;

  @Autowired UserRepository repository;

  @Autowired PasswordEncoder passwordEncoder;

  @Autowired LoginThrottle throttle;

  @Autowired Clock clock;

  @Autowired PlatformTransactionManager transactionManager;

  @Test
  void ofTwoFirstUsersCreatedAtTheSameMomentOnlyOneIsCreated() throws Exception {
    List<@Nullable Throwable> outcomes =
        atTheSameMoment(
            () -> users.createFirstUser("rina", "Rina Wulandari", PASSWORD),
            () -> users.createFirstUser("sari", "Sari Dewi", PASSWORD));

    assertThat(repository.count()).isEqualTo(1);
    assertThat(outcomes)
        .filteredOn(outcome -> outcome != null)
        .singleElement(InstanceOfAssertFactories.THROWABLE)
        .isInstanceOf(UserRefusedException.class)
        .hasMessage("A user already exists, so this is not the first one.");
  }

  @Test
  void aLoginNameTakenAtTheSameMomentIsRefused() throws Exception {
    UserService service =
        new UserService(repository, bothWaitingFor(passwordEncoder), throttle, clock);
    // A service made here has no @Transactional proxy, so each creation gets its transaction here.
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);

    List<@Nullable Throwable> outcomes =
        atTheSameMoment(
            () ->
                transaction.executeWithoutResult(
                    status -> service.create("rina", "Rina Wulandari", PASSWORD)),
            () ->
                transaction.executeWithoutResult(
                    status -> service.create("RINA", "Rina Kusuma", PASSWORD)));

    assertThat(repository.count()).isEqualTo(1);
    assertThat(outcomes)
        .filteredOn(outcome -> outcome != null)
        .singleElement(InstanceOfAssertFactories.THROWABLE)
        .isInstanceOfSatisfying(
            UserRefusedException.class,
            refused ->
                assertThat(refused.refusals())
                    .extracting(Refusal::field, Refusal::code)
                    .containsExactly(tuple("loginName", "LOGIN_NAME_TAKEN")))
        .hasMessageEndingWith("is taken.");
  }

  @Test
  void aDisabledUserDisablesNobodyElse() {
    UUID rina = users.create("rina", "Rina Wulandari", PASSWORD);
    UUID bayu = users.create("bayu", "Bayu Santoso", PASSWORD);
    UUID sari = users.create("sari", "Sari Dewi", PASSWORD);
    users.disable(bayu, new ExpectedVersion(0), rina);

    // Version 7 is one sari never reached: the caller is refused before the version is compared.
    for (long version : new long[] {0, 7}) {
      assertThatThrownBy(() -> users.disable(sari, new ExpectedVersion(version), bayu))
          .isInstanceOf(CallerDisabledException.class)
          .hasMessage("The user who asks for this change is disabled.");

      assertThat(repository.findById(sari))
          .hasValueSatisfying(user -> {
            assertThat(user.isDisabled()).isFalse();
            assertThat(user.version()).isZero();
          });
    }
  }

  @Test
  void aUserDisabledAMomentEarlierDoesNotEnableThemselves() {
    UUID rina = users.create("rina", "Rina Wulandari", PASSWORD);
    UUID bayu = users.create("bayu", "Bayu Santoso", PASSWORD);
    users.disable(bayu, new ExpectedVersion(0), rina);

    // Version 0 is the one from before the disable: the caller is refused before it is compared.
    for (long version : new long[] {1, 0}) {
      assertThatThrownBy(() -> users.enable(bayu, new ExpectedVersion(version), bayu))
          .isInstanceOf(CallerDisabledException.class)
          .hasMessage("The user who asks for this change is disabled.");

      assertThat(repository.findById(bayu))
          .hasValueSatisfying(user -> {
            assertThat(user.isDisabled()).isTrue();
            assertThat(user.version()).isEqualTo(1);
          });
    }
  }

  @Test
  void usersAreLockedInTheOrderOfTheirIds() {
    UUID lower = new UUID(0, 1);
    UUID higher = new UUID(0, 2);
    // Each save commits on its own. The higher id goes in first, so the rows lie in the table in
    // the opposite order of their ids.
    repository.save(new User(higher, "bayu", "Bayu Santoso", "any hash", clock.instant()));
    repository.save(new User(lower, "rina", "Rina Wulandari", "any hash", clock.instant()));

    // PostgreSQL sorts the rows first and then locks them as it returns them, so the order they
    // come back in is the order they were locked in. That holds because nothing changes an id
    // while the query waits for a lock.
    List<User> locked =
        new TransactionTemplate(transactionManager)
            .execute(status -> repository.findAllForChange(List.of(higher, lower)));

    assertThat(locked).extracting(User::id).containsExactly(lower, higher);
  }

  /**
   * Hashes as the given encoder does, once two hashings have been asked for. The password is hashed
   * after the login name is checked and before the user is inserted, so neither of two creations
   * can insert before the other has found the name free. Without the wait, one may commit before
   * the other looks the name up, and the unique index is never reached.
   */
  private static PasswordEncoder bothWaitingFor(PasswordEncoder encoder) {
    CyclicBarrier both = new CyclicBarrier(2);
    return new PasswordEncoder() {
      @Override
      public @Nullable String encode(@Nullable CharSequence rawPassword) {
        try {
          both.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException | BrokenBarrierException | TimeoutException failed) {
          throw new IllegalStateException("The other creation never got to its hashing.", failed);
        }
        return encoder.encode(rawPassword);
      }

      @Override
      public boolean matches(@Nullable CharSequence rawPassword, @Nullable String encodedPassword) {
        return encoder.matches(rawPassword, encodedPassword);
      }
    };
  }

  /** Runs each at the same moment, and gives what each threw, or null when it went through. */
  private static List<@Nullable Throwable> atTheSameMoment(Runnable... actions)
      throws InterruptedException {
    CountDownLatch start = new CountDownLatch(1);
    List<Future<?>> running = new ArrayList<>();
    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      for (Runnable action : actions) {
        running.add(
            executor.submit(() -> {
              start.await();
              action.run();
              return null;
            }));
      }
      start.countDown();
    }
    List<@Nullable Throwable> outcomes = new ArrayList<>();
    for (Future<?> done : running) {
      try {
        done.get();
        outcomes.add(null);
      } catch (ExecutionException failed) {
        outcomes.add(failed.getCause());
      }
    }
    return outcomes;
  }
}
