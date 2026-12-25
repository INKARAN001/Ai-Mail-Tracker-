-- Application board.

-- Which card an email belongs to, and when the board step read it (each email is read once).
ALTER TABLE emails ADD COLUMN process_id UUID REFERENCES processes (id) ON DELETE SET NULL;
ALTER TABLE emails ADD COLUMN tracked_at TIMESTAMPTZ;
CREATE INDEX emails_to_track ON emails (account_id, received_at)
    WHERE tracked_at IS NULL AND processed_at IS NOT NULL;
CREATE INDEX emails_process ON emails (process_id) WHERE process_id IS NOT NULL;

-- Matching an email to a card: by company name without suffixes ("ultra aluminium" for
-- "Ultra Aluminium (Pvt) Ltd"), or by the company's email domain (careers@3cs.lk -> 3cs.lk).
ALTER TABLE processes ADD COLUMN company_key VARCHAR(200);
UPDATE processes SET company_key = lower(company);
ALTER TABLE processes ALTER COLUMN company_key SET NOT NULL;
ALTER TABLE processes ADD COLUMN company_domain VARCHAR(253);

-- One card per company, as the plan says.
CREATE UNIQUE INDEX processes_one_card_per_company ON processes (user_id, type, company_key);
CREATE INDEX processes_company_domain ON processes (user_id, type, company_domain)
    WHERE company_domain IS NOT NULL;
