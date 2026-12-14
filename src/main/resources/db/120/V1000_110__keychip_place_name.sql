-- Shop name of the cabinet a keychip belongs to, sent at power on and written into its playlogs.
ALTER TABLE user_keychip
    ADD COLUMN place_name VARCHAR(64) NOT NULL DEFAULT '';
