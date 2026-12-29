package com.niskora.identity.security;

import java.io.Serial;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * The user a session belongs to, as Spring Security keeps it in the session. The password hash is
 * there only while the login is checked, and is erased once it has been.
 */
public final class LoggedInUser implements UserDetails, CredentialsContainer {

  @Serial private static final long serialVersionUID = 1L;

  private final UUID id;
  private final String loginName;
  private final String fullName;
  private final boolean enabled;
  private final long sessionVersion;
  private @Nullable String passwordHash;

  public LoggedInUser(
      UUID id,
      String loginName,
      String fullName,
      boolean enabled,
      long sessionVersion,
      @Nullable String passwordHash) {
    this.id = id;
    this.loginName = loginName;
    this.fullName = fullName;
    this.enabled = enabled;
    this.sessionVersion = sessionVersion;
    this.passwordHash = passwordHash;
  }

  public UUID id() {
    return id;
  }

  public String loginName() {
    return loginName;
  }

  public String fullName() {
    return fullName;
  }

  /**
   * The account's session version when it logged in (PLT-20). Disabling an enabled account raises
   * it, so a session that holds an older one has ended.
   */
  public long sessionVersion() {
    return sessionVersion;
  }

  @Override
  public String getUsername() {
    return loginName;
  }

  @Override
  public @Nullable String getPassword() {
    return passwordHash;
  }

  /** There are no roles in v1 (PLT-15). */
  @Override
  public Collection<? extends GrantedAuthority> getAuthorities() {
    return List.of();
  }

  /**
   * Whether the account was enabled when it logged in (PLT-20). {@code DisabledAccountFilter} ends
   * a session whose account has been disabled since.
   */
  @Override
  public boolean isEnabled() {
    return enabled;
  }

  @Override
  public void eraseCredentials() {
    passwordHash = null;
  }
}
