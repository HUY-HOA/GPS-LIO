-- Standardize GPS-LIO account roles to match COC-LIO and AUTU-LIO.
-- This changes only the role column; user IDs and all referencing records stay intact.

ALTER TABLE users
ADD COLUMN standardized_role TEXT NOT NULL DEFAULT 'CUSTOMER'
CHECK (standardized_role IN ('CUSTOMER', 'OWNER'));

UPDATE users
SET standardized_role = CASE role
  WHEN 'admin' THEN 'OWNER'
  ELSE 'CUSTOMER'
END;

ALTER TABLE users DROP COLUMN role;
ALTER TABLE users RENAME COLUMN standardized_role TO role;

CREATE UNIQUE INDEX IF NOT EXISTS idx_users_single_owner
ON users(role)
WHERE role = 'OWNER';
