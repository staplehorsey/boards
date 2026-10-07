-- Sessions signed in through single sign-on remember where to renew them
-- (the provider's sign-in path), so that a workspace's SSO session timeout
-- (settings saml.custom-timeout-secs, the original's) can end them early and
-- the app can offer to extend them.
ALTER TABLE sessions ADD COLUMN sso_renew text;
