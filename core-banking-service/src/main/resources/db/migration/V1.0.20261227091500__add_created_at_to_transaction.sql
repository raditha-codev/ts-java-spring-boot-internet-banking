ALTER TABLE `banking_core_transaction`
    ADD COLUMN `created_at` timestamp(6) DEFAULT CURRENT_TIMESTAMP(6);
