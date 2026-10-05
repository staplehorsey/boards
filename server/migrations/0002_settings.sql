-- Server settings made at runtime (e.g. the identity provider app it set up).
CREATE TABLE settings (
    key   text PRIMARY KEY,
    value text NOT NULL
);
