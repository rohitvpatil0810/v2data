-- Passwords are no longer collected at registration. An unverified account
-- has no password until the user sets one after proving mailbox ownership
-- through the verification token.
ALTER TABLE users ALTER COLUMN hashed_password DROP NOT NULL;
