-- Raised each time an enabled account is disabled. A session remembers the number it was opened
-- with, so a disable ends it for good, even once the account is enabled again (PLT-20).
--
-- The default stays, so the previous release, which does not know the column, can still add a
-- user after this migration (ENG-62).
ALTER TABLE identity.users
    ADD COLUMN session_version bigint NOT NULL DEFAULT 0;
