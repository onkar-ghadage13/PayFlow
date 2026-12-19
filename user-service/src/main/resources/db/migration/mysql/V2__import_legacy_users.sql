-- One-time identity cutover from the former monolith schema. IDs and BCrypt hashes are preserved.
SET @legacy_users_exist = (
    SELECT COUNT(*) FROM information_schema.tables
    WHERE table_schema = 'payflow' AND table_name = 'users'
);
SET @legacy_users_copy_sql = IF(@legacy_users_exist > 0,
    'INSERT IGNORE INTO payflow_users.users (id, name, email, phone_number, password_hash, role, kyc_status, created_at) SELECT id, name, email, phone_number, password_hash, role, kyc_status, created_at FROM payflow.users',
    'SELECT 1');
PREPARE copy_legacy_users FROM @legacy_users_copy_sql;
EXECUTE copy_legacy_users;
DEALLOCATE PREPARE copy_legacy_users;
