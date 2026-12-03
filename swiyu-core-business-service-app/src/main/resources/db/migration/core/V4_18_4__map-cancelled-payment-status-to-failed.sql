-- The CANCELLED payment status was removed: a payment that the payer cancelled or aborted ends as FAILED,
-- like a declined or expired one. Map the existing rows so they match the remaining states.
UPDATE payment
SET status = 'FAILED'
WHERE status = 'CANCELLED';
