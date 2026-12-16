-- How often a submission was submitted; more than zero means a resubmission. A submission submitted before counts as
-- submitted once, so an open information request can still be answered.
-- Expand: previous CBS releases can still insert rows without submission_count.
-- Contract: https://jira.bit.admin.ch/browse/EID-7646
ALTER TABLE trust_onboarding_submission
    ADD COLUMN submission_count INTEGER NOT NULL DEFAULT 0;
UPDATE trust_onboarding_submission
SET submission_count = 1
WHERE submitted_at IS NOT NULL;
