/**
 * The API conventions every module's controllers share: {@link Problems} for the Problem Details
 * errors (ENG-65), {@link Sorting} for the sort parameter, and {@link PagedList} for a page of
 * results (ENG-76 to ENG-79). They are plain helpers with no role suffix, so they sit in a package
 * of their own (ENG-96).
 */
@NamedInterface("api")
package com.niskora.common.api;

import org.springframework.modulith.NamedInterface;
