ALTER TABLE `banking_core_transaction`
    ADD COLUMN `created_at` timestamp(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);

CREATE INDEX `idx_banking_core_transaction_account_created_at`
    ON `banking_core_transaction` (`account_id`, `created_at`);
