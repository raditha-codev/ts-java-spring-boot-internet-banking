ALTER TABLE `banking_core_transaction`
    ADD COLUMN `created_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP;

CREATE INDEX `idx_transaction_account_created_at`
    ON `banking_core_transaction` (`account_id`, `created_at`);
