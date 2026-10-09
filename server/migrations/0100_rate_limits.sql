-- Rate limits counted for all server processes at once (HUB_BUS=postgres:
-- several processes behind a load balancer). One row per key, its window's
-- start and the attempts in it (accounts::Limiter). Old rows are forgotten.
CREATE TABLE rate_limits (
    key          text PRIMARY KEY,
    window_start timestamptz NOT NULL,
    hits         integer NOT NULL
);
CREATE INDEX rate_limits_window ON rate_limits (window_start);
