
-- V24: Provision dedicated loan offer expiration system actor.
--
-- This identity is reserved for internal automated processing.
-- Interactive authentication is prohibited by the Java security layer.


-- ==========================================
-- VERIFY RESERVED IDENTITY AVAILABILITY
-- ==========================================

DO $$
BEGIN

    IF EXISTS (
        SELECT 1
        FROM user_accounts
        WHERE id = '00000000-0000-4000-8000-000000000001'
           OR LOWER(email) =
                'loan-expiration@system.fincore.invalid'
           OR role = 'SYSTEM'
    ) THEN

        RAISE EXCEPTION
            'Reserved system actor identity already exists';

    END IF;

END;
$$;


-- ==========================================
-- EXTEND ACCOUNT ROLE CONSTRAINT
-- ==========================================

ALTER TABLE user_accounts
DROP CONSTRAINT chk_user_accounts_role;

ALTER TABLE user_accounts
ADD CONSTRAINT chk_user_accounts_role
CHECK (
    role IN (
        'BORROWER',
        'OPERATIONS',
        'ADMIN',
        'SYSTEM'
    )
);


-- ==========================================
-- PROTECT RESERVED SYSTEM IDENTITY
-- ==========================================

ALTER TABLE user_accounts
ADD CONSTRAINT chk_user_accounts_system_identity
CHECK (

    (
        role = 'SYSTEM'

        AND id =
            '00000000-0000-4000-8000-000000000001'

        AND email =
            'loan-expiration@system.fincore.invalid'

        AND customer_id IS NULL

        AND password_hash = '!SYSTEM_AUTH_DISABLED!'
    )

    OR

    (
        role <> 'SYSTEM'

        AND id <>
            '00000000-0000-4000-8000-000000000001'

        AND LOWER(email) <>
            'loan-expiration@system.fincore.invalid'
    )
);


-- ==========================================
-- PROVISION DEDICATED SYSTEM ACCOUNT
-- ==========================================

INSERT INTO user_accounts (
    id,
    customer_id,
    email,
    password_hash,
    role,
    status
)
VALUES (
    '00000000-0000-4000-8000-000000000001',
    NULL,
    'loan-expiration@system.fincore.invalid',
    '!SYSTEM_AUTH_DISABLED!',
    'SYSTEM',
    'ACTIVE'
);


-- ==========================================
-- PROTECT SYSTEM ACCOUNT IDENTITY
-- ==========================================

CREATE FUNCTION protect_system_actor_identity()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN

    IF OLD.id =
        '00000000-0000-4000-8000-000000000001'
    THEN

        IF TG_OP = 'DELETE' THEN

            RAISE EXCEPTION
                'System actor cannot be deleted'
                USING ERRCODE = '23514';

        END IF;

        IF NEW.id IS DISTINCT FROM OLD.id
           OR NEW.email IS DISTINCT FROM OLD.email
           OR NEW.role IS DISTINCT FROM OLD.role
           OR NEW.customer_id IS DISTINCT FROM OLD.customer_id
           OR NEW.password_hash IS DISTINCT FROM OLD.password_hash
           OR NEW.created_at IS DISTINCT FROM OLD.created_at
        THEN

            RAISE EXCEPTION
                'System actor identity cannot be modified'
                USING ERRCODE = '23514';

        END IF;

    END IF;

    IF TG_OP = 'DELETE' THEN

        RETURN OLD;

    END IF;

    RETURN NEW;

END;
$$;


-- ==========================================
-- REGISTER SYSTEM IDENTITY PROTECTION
-- ==========================================

CREATE TRIGGER trg_protect_system_actor_identity
BEFORE UPDATE OR DELETE
ON user_accounts
FOR EACH ROW
EXECUTE FUNCTION protect_system_actor_identity();
