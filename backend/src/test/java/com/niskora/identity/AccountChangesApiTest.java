package com.niskora.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.niskora.DatabaseTest;
import com.niskora.common.ExpectedVersion;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Changing an account over HTTP (PLT-16, PLT-17, PLT-20): resetting another user's password,
 * disabling and enabling an account, and changing your own password, each a verb sub-path (ENG-70)
 * that names the version it is based on (ENG-87). Each test drives the API as the browser does,
 * logged in as rina, with bayu as the other user. The one exception is the login overtaken by a
 * disable, which calls {@link LoginService} itself to act between its steps.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DatabaseTest
class AccountChangesApiTest {

  private static final String USERS = UsersController.PATH;
  private static final String PASSWORD = "correct horse battery";
  private static final String BAYU_PASSWORD = "bayu's own password";
  private static final String NEW_PASSWORD = "a brand new password";

  /** An {@code If-Match} naming a version no account in these tests has reached. */
  private static final String STALE = "\"7\"";

  @Autowired MockMvc mvc;

  @Autowired UserService users;

  @Autowired JdbcClient jdbc;

  @Autowired PlatformTransactionManager transactionManager;

  @Autowired UserDetailsService userDetailsService;

  @Autowired LoginThrottle throttle;

  @Autowired SecurityContextRepository contextRepository;

  @Autowired CookieCsrfTokenRepository csrfTokenRepository;

  @Autowired PasswordEncoder passwordEncoder;

  private UUID rina;
  private UUID bayu;
  private Browser rinas;

  @BeforeEach
  void logInAsRina() throws Exception {
    rina = users.create("rina", "Rina Wulandari", PASSWORD);
    bayu = users.create("bayu", "Bayu Santoso", BAYU_PASSWORD);
    rinas = logIn("rina", PASSWORD);
  }

  @Test
  void anAccountIsReadWithItsVersionAsItsETag() throws Exception {
    rinas
        .get(USERS + "/" + bayu)
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"0\""))
        .andExpect(jsonPath("$.version").value(0))
        .andExpect(jsonPath("$.isDisabled").value(false));
    rinas
        .get(USERS)
        .andExpect(jsonPath("$.data[0].version").value(0))
        .andExpect(jsonPath("$.data[0].isDisabled").value(false));
  }

  @Test
  void resettingAPasswordAnswersWithTheNewVersion() throws Exception {
    rinas
        .change(reset(bayu), password(NEW_PASSWORD), "\"0\"")
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"1\""))
        .andExpect(jsonPath("$.id").value(bayu.toString()))
        .andExpect(jsonPath("$.version").value(1));

    logInFails("bayu", BAYU_PASSWORD, "BAD_CREDENTIALS");
    logIn("bayu", NEW_PASSWORD);
  }

  @Test
  void aChangeWithoutIfMatchIsRefusedWith428() throws Exception {
    rinas
        .change(reset(bayu), password(NEW_PASSWORD), null)
        .andExpect(status().isPreconditionRequired())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("IF_MATCH_REQUIRED"));
    logIn("bayu", BAYU_PASSWORD);
  }

  @Test
  void anIfMatchThatNamesNoVersionIsABadRequest() throws Exception {
    for (String ifMatch : new String[] {"*", "W/\"0\"", "0", "\"zero\""}) {
      rinas
          .change(reset(bayu), password(NEW_PASSWORD), ifMatch)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("IF_MATCH_INVALID"));
    }
  }

  @Test
  void aChangeBasedOnAnOlderVersionIsRefusedWith412NamingWhoChangedItAndWhen() throws Exception {
    UUID sari = users.create("sari", "Sari Dewi", PASSWORD);
    logIn("sari", PASSWORD)
        .change(reset(bayu), password("sari's choice of password"), "\"0\"")
        .andExpect(status().isOk());

    rinas
        .change(reset(bayu), password(NEW_PASSWORD), "\"0\"")
        .andExpect(status().isPreconditionFailed())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("VERSION_MISMATCH"))
        .andExpect(jsonPath("$.changedBy.id").value(sari.toString()))
        .andExpect(jsonPath("$.changedBy.fullName").value("Sari Dewi"))
        .andExpect(jsonPath("$.changedAt").value(matchesPattern("\\d{4}-\\d\\d-\\d\\dT.*Z")));

    // Nothing was merged: Sari's password stands.
    logInFails("bayu", NEW_PASSWORD, "BAD_CREDENTIALS");
    logIn("bayu", "sari's choice of password");
  }

  @Test
  void aRepeatOfAChangeIsAnsweredAsTheFirstWasWithItsETag() throws Exception {
    UUID key = UUID.randomUUID();
    rinas.change(reset(bayu), password(NEW_PASSWORD), "\"0\"", key).andExpect(status().isOk());

    rinas
        .change(reset(bayu), password(NEW_PASSWORD), "\"0\"", key)
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"1\""))
        .andExpect(jsonPath("$.version").value(1));
    rinas.get(USERS + "/" + bayu).andExpect(header().string("ETag", "\"1\""));
  }

  @Test
  void nobodyResetsTheirOwnPasswordSinceChangingItAsksForTheCurrentOne() throws Exception {
    rinas
        .change(reset(rina), password(NEW_PASSWORD), "\"0\"")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CANNOT_RESET_OWN_PASSWORD"));
    logIn("rina", PASSWORD);
  }

  @Test
  void aShortPasswordIsAFieldErrorAndABlankOneABadRequest() throws Exception {
    rinas
        .change(reset(bayu), password("short"), "\"0\"")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].pointer").value("/password"))
        .andExpect(jsonPath("$.errors[0].code").value("TOO_SHORT"));
    rinas
        .change(reset(bayu), password(" "), "\"0\"")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].pointer").value("/password"))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
  }

  @Test
  void anUnknownAccountIsNotFound() throws Exception {
    rinas
        .change(reset(UUID.randomUUID()), password(NEW_PASSWORD), "\"0\"")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  void disablingAnUnknownAccountIsNotFound() throws Exception {
    rinas
        .change(disable(UUID.randomUUID()), null, "\"0\"")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  void aDisabledAccountsOpenSessionsEndAtOnceAndItCannotLogIn() throws Exception {
    Browser bayus = logIn("bayu", BAYU_PASSWORD);

    rinas
        .change(disable(bayu), null, "\"0\"")
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"1\""))
        .andExpect(jsonPath("$.isDisabled").value(true))
        .andExpect(jsonPath("$.version").value(1));

    assertSessionEnded(bayus);
    logInFails("bayu", BAYU_PASSWORD, "ACCOUNT_DISABLED");
    // Only the right password learns that the account is disabled.
    logInFails("bayu", "a wrong password", "BAD_CREDENTIALS");
    rinas.get(USERS + "/" + bayu).andExpect(jsonPath("$.isDisabled").value(true));
  }

  @Test
  void aSessionEndsWhenItsAccountIsMarkedDisabledAndNothingElseChanges() throws Exception {
    Browser bayus = logIn("bayu", BAYU_PASSWORD);

    // As the previous release disables an account, which does not know the session version.
    jdbc.sql("UPDATE identity.users SET is_disabled = true WHERE id = :id")
        .param("id", bayu)
        .update();

    assertSessionEnded(bayus);
  }

  @Test
  void anEnabledAccountLogsInAgain() throws Exception {
    rinas.change(disable(bayu), null, "\"0\"").andExpect(status().isOk());

    rinas
        .change(enable(bayu), null, "\"1\"")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isDisabled").value(false))
        .andExpect(jsonPath("$.version").value(2));
    logIn("bayu", BAYU_PASSWORD);
  }

  @Test
  void aSessionOpenedBeforeADisableStaysEndedOnceTheAccountIsEnabled() throws Exception {
    Browser laptop = logIn("bayu", BAYU_PASSWORD);
    Browser phone = logIn("bayu", BAYU_PASSWORD);

    disableAndEnableBayu();

    assertSessionEnded(laptop);
    assertSessionEnded(phone);
  }

  @Test
  void aSessionOpenedBeforeADisableChangesNothingOnceTheAccountIsEnabled() throws Exception {
    Browser bayus = logIn("bayu", BAYU_PASSWORD);

    disableAndEnableBayu();

    bayus
        .change(reset(rina), password(NEW_PASSWORD), "\"0\"")
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    rinas.get(USERS + "/" + rina).andExpect(header().string("ETag", "\"0\""));
  }

  @Test
  void aLoginAfterTheAccountIsEnabledLastsUntilTheNextDisable() throws Exception {
    disableAndEnableBayu();
    Browser bayus = logIn("bayu", BAYU_PASSWORD);
    bayus.get(SessionController.PATH).andExpect(status().isOk());

    rinas.change(disable(bayu), null, "\"2\"").andExpect(status().isOk());
    rinas.change(enable(bayu), null, "\"3\"").andExpect(status().isOk());

    assertSessionEnded(bayus);
  }

  @Test
  void twoRequestsThatEndTheSameSessionBothAnswerAsWithoutOne() throws Exception {
    // As if another request of the session had ended it a moment before this one does.
    MockHttpSession endedTwice =
        new MockHttpSession() {
          @Override
          public void invalidate() {
            super.invalidate();
            super.invalidate();
          }
        };
    Browser bayus = new Browser(mvc).withSession(endedTwice).visit();
    bayus.post(SessionController.PATH, login("bayu", BAYU_PASSWORD)).andExpect(status().isOk());
    assertThat(bayus.sessionId()).isEqualTo(endedTwice.getId());

    disableAndEnableBayu();

    assertSessionEnded(bayus);
  }

  @Test
  void aLoginOvertakenByADisableAndAnEnableGivesNoSession() throws Exception {
    AtomicInteger passwordChecks = new AtomicInteger();
    // Both changes happen after the login has read the account and before it starts the session.
    PasswordEncoder overtaken =
        new PasswordEncoder() {
          @Override
          public @Nullable String encode(@Nullable CharSequence rawPassword) {
            return passwordEncoder.encode(rawPassword);
          }

          @Override
          public boolean matches(
              @Nullable CharSequence rawPassword, @Nullable String encodedPassword) {
            passwordChecks.incrementAndGet();
            users.disable(bayu, new ExpectedVersion(0), rina);
            users.enable(bayu, new ExpectedVersion(1), rina);
            return passwordEncoder.matches(rawPassword, encodedPassword);
          }
        };
    LoginService logins =
        new LoginService(
            userDetailsService, overtaken, throttle, contextRepository, csrfTokenRepository);
    MockHttpServletRequest request = new MockHttpServletRequest();
    try {
      logins.logIn("bayu", BAYU_PASSWORD, request, new MockHttpServletResponse());
    } finally {
      // logIn leaves the user on this thread, which the test keeps using.
      SecurityContextHolder.clearContext();
    }

    assertThat(passwordChecks).hasValue(1);
    MockHttpSession session = (MockHttpSession) Objects.requireNonNull(request.getSession(false));
    assertSessionEnded(new Browser(mvc).withSession(session));
  }

  @Test
  void disablingAnAccountEndsNoOtherUsersSession() throws Exception {
    users.create("sari", "Sari Dewi", PASSWORD);
    Browser saris = logIn("sari", PASSWORD);

    rinas.change(disable(bayu), null, "\"0\"").andExpect(status().isOk());

    saris.get(SessionController.PATH).andExpect(status().isOk());
    rinas.get(SessionController.PATH).andExpect(status().isOk());
  }

  @Test
  void aRefusedDisableLeavesTheOpenSessionsAsTheyWere() throws Exception {
    Browser bayus = logIn("bayu", BAYU_PASSWORD);

    rinas.change(disable(bayu), null, STALE).andExpect(status().isPreconditionFailed());

    bayus.get(SessionController.PATH).andExpect(status().isOk());
  }

  @Test
  void disablingADisabledAccountChangesNothing() throws Exception {
    rinas.change(disable(bayu), null, "\"0\"").andExpect(status().isOk());

    rinas
        .change(disable(bayu), null, "\"1\"")
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"1\""))
        .andExpect(jsonPath("$.isDisabled").value(true));
  }

  @Test
  void nobodyDisablesTheirOwnAccount() throws Exception {
    rinas
        .change(disable(rina), null, "\"0\"")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CANNOT_DISABLE_OWN_ACCOUNT"));
    rinas.get(SessionController.PATH).andExpect(status().isOk());
  }

  @Test
  void ofTwoUsersWhoDisableEachOtherAtTheSameMomentOneStaysEnabled() throws Exception {
    Browser bayus = logIn("bayu", BAYU_PASSWORD);
    UUID rinasKey = UUID.randomUUID();
    UUID bayusKey = UUID.randomUUID();

    List<Future<ResultActions>> running = new ArrayList<>();
    List<ResultActions> answers = new ArrayList<>();
    // The requests wait for the locks of the transaction, so it has to end before anything waits
    // for them to finish. The executor is not closed, since close() waits without a limit: what
    // still runs at the end is cancelled, and given a limited time to stop.
    ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    try {
      // Started together, one request could finish before the other one is let in, which would
      // then be refused at the door. So both rows are held here until both requests wait for them.
      new TransactionTemplate(transactionManager)
          .executeWithoutResult(transaction -> {
            int holder = jdbc.sql("SELECT pg_backend_pid()").query(Integer.class).single();
            jdbc.sql("SELECT id FROM identity.users ORDER BY id FOR UPDATE")
                .query(UUID.class)
                .list();
            running.add(
                executor.submit(() -> rinas.change(disable(bayu), null, "\"0\"", rinasKey)));
            running.add(
                executor.submit(() -> bayus.change(disable(rina), null, "\"0\"", bayusKey)));
            await()
                .atMost(Duration.ofSeconds(10))
                .untilAsserted(() ->
                    assertThat(waitingBehind(holder))
                        .as("requests waiting for the held rows")
                        .isEqualTo(2));
          });
      // The end of the transaction only lets the requests go on.
      for (Future<ResultActions> request : running) {
        answers.add(request.get(10, TimeUnit.SECONDS));
      }
    } finally {
      executor.shutdownNow();
      try {
        executor.awaitTermination(10, TimeUnit.SECONDS);
      } catch (InterruptedException interrupted) {
        // Thrown on from here, it would take the place of what made the test fail.
        Thread.currentThread().interrupt();
      }
    }

    assertThat(
            jdbc.sql("SELECT count(*) FROM identity.users WHERE NOT is_disabled")
                .query(Integer.class)
                .single())
        .as("enabled accounts")
        .isEqualTo(1);
    List<Disabling> byStatus =
        Stream.of(
                new Disabling(rina, "rina", PASSWORD, rinas, rinasKey, answers.get(0)),
                new Disabling(bayu, "bayu", BAYU_PASSWORD, bayus, bayusKey, answers.get(1)))
            .sorted(Comparator.comparingInt(Disabling::status))
            .toList();
    assertThat(byStatus).extracting(Disabling::status).containsExactly(200, 401);
    Disabling winner = byStatus.get(0);
    Disabling loser = byStatus.get(1);
    loser.answer().andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    // The loser asked to disable the winner, whose account stays as it was.
    assertThat(
            jdbc.sql("SELECT version FROM identity.users WHERE id = :id")
                .param("id", winner.user())
                .query(Long.class)
                .single())
        .isZero();
    assertThat(jdbc.sql("SELECT key FROM common.idempotency_keys").query(UUID.class).list())
        .containsExactly(winner.key());

    winner.browser().get(SessionController.PATH).andExpect(status().isOk());
    loser.browser().get(SessionController.PATH).andExpect(status().isUnauthorized());
    logInFails(loser.loginName(), loser.password(), "ACCOUNT_DISABLED");
  }

  @Test
  void aUserChangesTheirOwnPasswordAndStaysLoggedIn() throws Exception {
    rinas
        .change(changePassword(rina), passwordChange(PASSWORD, NEW_PASSWORD), "\"0\"")
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"1\""))
        .andExpect(jsonPath("$.version").value(1));

    rinas.get(SessionController.PATH).andExpect(status().isOk());
    logInFails("rina", PASSWORD, "BAD_CREDENTIALS");
    logIn("rina", NEW_PASSWORD);
  }

  @Test
  void aWrongCurrentPasswordAndAShortNewOneAreFieldErrorsAtOnce() throws Exception {
    rinas
        .change(changePassword(rina), passwordChange("not my password", "short"), "\"0\"")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].pointer").value("/currentPassword"))
        .andExpect(jsonPath("$.errors[0].code").value("WRONG_PASSWORD"))
        .andExpect(jsonPath("$.errors[1].pointer").value("/newPassword"))
        .andExpect(jsonPath("$.errors[1].code").value("TOO_SHORT"));
    logIn("rina", PASSWORD);
  }

  @Test
  void blankPasswordsAreABadRequest() throws Exception {
    rinas
        .change(changePassword(rina), passwordChange("", " "), "\"0\"")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].pointer").value("/currentPassword"))
        .andExpect(jsonPath("$.errors[1].pointer").value("/newPassword"));
  }

  @Test
  void nobodyChangesAnotherUsersPasswordThisWay() throws Exception {
    rinas
        .change(changePassword(bayu), passwordChange(BAYU_PASSWORD, NEW_PASSWORD), "\"0\"")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CAN_ONLY_CHANGE_OWN_PASSWORD"));
    logIn("bayu", BAYU_PASSWORD);
  }

  @Test
  void changingYourOwnPasswordNamesTheVersionToo() throws Exception {
    rinas
        .change(changePassword(rina), passwordChange(PASSWORD, NEW_PASSWORD), "\"0\"")
        .andExpect(status().isOk());

    rinas
        .change(changePassword(rina), passwordChange(NEW_PASSWORD, "yet another password"), "\"0\"")
        .andExpect(status().isPreconditionFailed())
        .andExpect(jsonPath("$.changedBy.fullName").value("Rina Wulandari"));
  }

  @Test
  void wrongCurrentPasswordsAreSlowedDownLikeFailedLogins() throws Exception {
    // A login name of its own: the throttle lives as long as the backend, across tests.
    UUID dewi = users.create("dewi", "Dewi Lestari", PASSWORD);
    Browser dewis = logIn("dewi", PASSWORD);
    for (int i = 0; i < LoginThrottle.FREE_FAILURES; i++) {
      dewis
          .change(changePassword(dewi), passwordChange("a wrong guess", NEW_PASSWORD), "\"0\"")
          .andExpect(status().isUnprocessableContent());
    }

    dewis
        .change(changePassword(dewi), passwordChange(PASSWORD, NEW_PASSWORD), "\"0\"")
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.code").value("TOO_MANY_LOGIN_ATTEMPTS"));
  }

  @Test
  void aRightCurrentPasswordEndsTheSlowDownEvenIfTheNewOneIsShort() throws Exception {
    // A login name of its own, as above.
    UUID fitri = users.create("fitri", "Fitri Handayani", PASSWORD);
    Browser fitris = logIn("fitri", PASSWORD);
    for (int i = 0; i < LoginThrottle.FREE_FAILURES - 1; i++) {
      fitris
          .change(changePassword(fitri), passwordChange("a wrong guess", NEW_PASSWORD), "\"0\"")
          .andExpect(status().isUnprocessableContent());
    }

    fitris
        .change(changePassword(fitri), passwordChange(PASSWORD, "short"), "\"0\"")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errors[0].pointer").value("/newPassword"))
        .andExpect(jsonPath("$.errors[0].code").value("TOO_SHORT"));

    fitris
        .change(changePassword(fitri), passwordChange("a wrong guess", NEW_PASSWORD), "\"0\"")
        .andExpect(status().isUnprocessableContent());
    fitris
        .change(changePassword(fitri), passwordChange(PASSWORD, NEW_PASSWORD), "\"0\"")
        .andExpect(status().isOk());
  }

  @Test
  void theOwnAccountRulesAnswerBeforeTheVersionIsCompared() throws Exception {
    rinas
        .change(reset(rina), password(NEW_PASSWORD), STALE)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CANNOT_RESET_OWN_PASSWORD"));
    rinas
        .change(disable(rina), null, STALE)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CANNOT_DISABLE_OWN_ACCOUNT"));
    rinas
        .change(changePassword(bayu), passwordChange(BAYU_PASSWORD, NEW_PASSWORD), STALE)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CAN_ONLY_CHANGE_OWN_PASSWORD"));
  }

  @Test
  void aStaleVersionAnswersBeforeTheNewPasswordOrTheAccountsStateIsChecked() throws Exception {
    rinas
        .change(reset(bayu), password("short"), STALE)
        .andExpect(status().isPreconditionFailed())
        .andExpect(jsonPath("$.code").value("VERSION_MISMATCH"));

    // Even a change that would leave the account as it is.
    rinas.change(disable(bayu), null, "\"0\"").andExpect(status().isOk());
    rinas
        .change(disable(bayu), null, "\"0\"")
        .andExpect(status().isPreconditionFailed())
        .andExpect(jsonPath("$.code").value("VERSION_MISMATCH"));
  }

  @Test
  void tryingToChangeAnotherUsersPasswordNeverSlowsDownTheirLogin() throws Exception {
    // A login name of its own, as above.
    UUID citra = users.create("citra", "Citra Lestari", PASSWORD);
    for (int i = 0; i < LoginThrottle.FREE_FAILURES; i++) {
      rinas
          .change(changePassword(citra), passwordChange("a wrong guess", NEW_PASSWORD), "\"0\"")
          .andExpect(status().isUnprocessableContent());
    }

    logIn("citra", PASSWORD);
  }

  @Test
  void aPasswordChangeOnAStaleVersionIsNotCountedAsAFailedLogin() throws Exception {
    // A login name of its own, as above.
    UUID eka = users.create("eka", "Eka Putri", PASSWORD);
    Browser ekas = logIn("eka", PASSWORD);
    for (int i = 0; i < LoginThrottle.FREE_FAILURES; i++) {
      ekas.change(changePassword(eka), passwordChange("a wrong guess", NEW_PASSWORD), STALE)
          .andExpect(status().isPreconditionFailed());
    }

    ekas.change(changePassword(eka), passwordChange(PASSWORD, NEW_PASSWORD), "\"0\"")
        .andExpect(status().isOk());
  }

  @Test
  void anAccountIsNeverDeleted() throws Exception {
    rinas
        .delete(USERS + "/" + bayu)
        .andExpect(status().isMethodNotAllowed())
        .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
  }

  /** How many database sessions wait for the holder's locks, directly or behind another waiter. */
  private int waitingBehind(int holder) {
    return jdbc.sql(
            """
            WITH RECURSIVE waiting AS (
                SELECT DISTINCT pid, pg_blocking_pids(pid) AS blockers
                FROM pg_locks
                WHERE NOT granted
            ), behind (pid) AS (
                SELECT CAST(:holder AS integer)
                UNION
                SELECT waiting.pid FROM waiting JOIN behind ON behind.pid = ANY (waiting.blockers)
            )
            SELECT count(*) - 1 FROM behind
            """)
        .param("holder", holder)
        .query(Integer.class)
        .single();
  }

  /** Rina disables bayu and enables the account again, with no request from bayu in between. */
  private void disableAndEnableBayu() throws Exception {
    rinas.change(disable(bayu), null, "\"0\"").andExpect(status().isOk());
    rinas.change(enable(bayu), null, "\"1\"").andExpect(status().isOk());
  }

  private static void assertSessionEnded(Browser browser) throws Exception {
    browser
        .get(SessionController.PATH)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  private Browser logIn(String loginName, String password) throws Exception {
    Browser browser = new Browser(mvc).visit();
    browser.post(SessionController.PATH, login(loginName, password)).andExpect(status().isOk());
    return browser;
  }

  private void logInFails(String loginName, String password, String code) throws Exception {
    new Browser(mvc)
        .visit()
        .post(SessionController.PATH, login(loginName, password))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value(code));
  }

  private static String reset(UUID id) {
    return USERS + "/" + id + "/reset-password";
  }

  private static String disable(UUID id) {
    return USERS + "/" + id + "/disable";
  }

  private static String enable(UUID id) {
    return USERS + "/" + id + "/enable";
  }

  private static String changePassword(UUID id) {
    return USERS + "/" + id + "/change-password";
  }

  private static String passwordChange(String currentPassword, String newPassword) {
    return """
    {"currentPassword": "%s", "newPassword": "%s"}\
    """
        .formatted(currentPassword, newPassword);
  }

  private static String password(String password) {
    return """
    {"password": "%s"}\
    """
        .formatted(password);
  }

  private static String login(String loginName, String password) {
    return """
    {"loginName": "%s", "password": "%s"}\
    """
        .formatted(loginName, password);
  }

  /** One user's request to disable the other, with what it was answered. */
  private record Disabling(
      UUID user,
      String loginName,
      String password,
      Browser browser,
      UUID key,
      ResultActions answer) {

    int status() {
      return answer.andReturn().getResponse().getStatus();
    }
  }
}
