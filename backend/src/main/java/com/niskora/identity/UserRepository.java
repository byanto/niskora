package com.niskora.identity;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface UserRepository extends JpaRepository<User, UUID> {

  /** The user with this login name whatever its case, as the unique index reads it. */
  @Query("SELECT u FROM User u WHERE lower(u.loginName) = lower(:loginName)")
  Optional<User> findByLoginName(String loginName);

  /**
   * Holds back every other user being created until this transaction ends, so a check of the users
   * that exist stays true until then. Reading the users goes on meanwhile.
   */
  @Modifying
  @Query(value = "LOCK TABLE identity.users IN SHARE ROW EXCLUSIVE MODE", nativeQuery = true)
  void lockAgainstNewUsers();

  /**
   * Whether a session of the user with this id may go on using the app: their account exists, is
   * not disabled, and still has the session version the session was opened with (PLT-20).
   */
  boolean existsByIdAndDisabledFalseAndSessionVersion(UUID id, long sessionVersion);

  /**
   * The user with this id, with their row locked until this transaction ends, so the version a
   * change checks stays the current one until the change is saved (ENG-87).
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT u FROM User u WHERE u.id = :id")
  Optional<User> findForChange(UUID id);

  /**
   * The users with these ids, each row locked as by {@link #findForChange}. The rows are locked in
   * the order of their ids, whatever order the ids are given in, so two changes that need the same
   * two users queue one behind the other instead of each holding one row and waiting for the other.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT u FROM User u WHERE u.id IN (:ids) ORDER BY u.id")
  List<User> findAllForChange(Collection<UUID> ids);
}
