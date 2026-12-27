package com.niskora.identity;

/** A rule a user's field breaks: the field, its stable code (ENG-82) and why, in English. */
record Refusal(String field, String code, String message) {}
