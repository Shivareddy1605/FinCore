ALTER TABLE user_accounts ADD COLUMN verified_mobile varchar(13) UNIQUE
 CHECK(verified_mobile ~ '^[+]91[6-9][0-9]{9}$');
-- Require older sessions to authenticate with the new second step.
UPDATE user_accounts SET token_version=token_version+1 WHERE role<>'SYSTEM';
CREATE TABLE identity_flow (
 id uuid PRIMARY KEY,
 stage text NOT NULL CHECK(stage IN ('phone','email','address','password','login','link')),
 mobile varchar(13), email varchar(254), user_id uuid REFERENCES user_accounts(id) ON DELETE CASCADE,
 version integer, digest text, tries smallint NOT NULL DEFAULT 0,
 expires_at timestamptz NOT NULL
);
CREATE INDEX flow_expiry ON identity_flow(expires_at);
CREATE TABLE delivery_limit (
 bucket text PRIMARY KEY,
 last_send timestamptz NOT NULL,
 window_start timestamptz NOT NULL,
 sent integer NOT NULL
);
