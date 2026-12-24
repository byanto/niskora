/**
 * Users and login (ENG-10): accounts with a login name and an Argon2 password hash, the server-side
 * session and its cookie, and the security of every endpoint (PLT-12 to PLT-19).
 */
@ApplicationModule(allowedDependencies = "common :: api")
package com.niskora.identity;

import org.springframework.modulith.ApplicationModule;
