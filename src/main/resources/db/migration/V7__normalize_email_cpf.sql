-- Forma canonica de e-mail (trim + lowercase) e CPF (11 digitos sem mascara).
-- Verifica os dados existentes (falha listando so ids, sem e-mail/CPF por LGPD), normaliza e cria CHECKs.
-- Os digitos verificadores do CPF sao validados aqui uma unica vez, sobre os dados existentes;
-- para dados novos quem valida e a aplicacao (IdentityNormalizer.isValidCpf).
-- Roda como dono da tabela (ignora RLS, ADR-010). Nao ha tabela nova, logo nenhuma policy/grant novo.
DO $$
DECLARE
    msg text := '';
    r record;
BEGIN
    -- 1. e-mail vazio ou acima de 254 caracteres
    FOR r IN SELECT string_agg(id::text, ', ' ORDER BY id::text) AS ids FROM users
             WHERE btrim(email) = '' OR length(btrim(email)) > 254 HAVING count(*) > 0 LOOP
        msg := msg || format('email vazio ou acima de 254 caracteres: ids %s; ', r.ids);
    END LOOP;

    -- 2. e-mails duplicados apos normalizar
    FOR r IN SELECT string_agg(id::text, ', ' ORDER BY id::text) AS ids FROM users
             GROUP BY lower(btrim(email)) HAVING count(*) > 1 LOOP
        msg := msg || format('email duplicado apos normalizar: ids %s; ', r.ids);
    END LOOP;

    -- 3. CPFs duplicados apos remover a mascara
    FOR r IN SELECT string_agg(id::text, ', ' ORDER BY id::text) AS ids FROM users
             GROUP BY regexp_replace(cpf, '\D', '', 'g') HAVING count(*) > 1 LOOP
        msg := msg || format('cpf duplicado apos normalizar: ids %s; ', r.ids);
    END LOOP;

    -- 4. CPF invalido: nao tem 11 digitos, sequencia repetida ou digito verificador incorreto
    FOR r IN
        SELECT string_agg(id::text, ', ' ORDER BY id::text) AS ids FROM (
            SELECT id, regexp_replace(cpf, '\D', '', 'g') AS d FROM users
        ) c
        WHERE d !~ '^[0-9]{11}$'
           OR d ~ '^(.)\1{10}$'
           OR (SELECT (sum(coalesce(nullif(substr(d, i, 1), '')::int, 0) * (11 - i)) * 10 % 11) % 10 FROM generate_series(1, 9) i)
                <> coalesce(nullif(substr(d, 10, 1), '')::int, -1)
           OR (SELECT (sum(coalesce(nullif(substr(d, i, 1), '')::int, 0) * (12 - i)) * 10 % 11) % 10 FROM generate_series(1, 10) i)
                <> coalesce(nullif(substr(d, 11, 1), '')::int, -1)
        HAVING count(*) > 0
    LOOP
        msg := msg || format('cpf invalido: ids %s; ', r.ids);
    END LOOP;

    IF msg <> '' THEN
        RAISE EXCEPTION 'normalize_email_cpf abortada, resolva manualmente: %', msg;
    END IF;
END
$$;

UPDATE users
SET email = lower(btrim(email)),
    cpf = regexp_replace(cpf, '\D', '', 'g')
WHERE email <> lower(btrim(email)) OR cpf !~ '^[0-9]{11}$';

ALTER TABLE users ADD CONSTRAINT ck_users_email_canonical CHECK (email = lower(btrim(email)));
ALTER TABLE users ADD CONSTRAINT ck_users_cpf_digits CHECK (cpf ~ '^[0-9]{11}$');
