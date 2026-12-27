-- A recomendacao de investimentos saiu do produto e deu lugar a analise da carteira (docs/specs/agente-de-investimentos.md).
-- Nada e apagado: os registros existentes ficam anonimos e fora de uso, e a aplicacao perde o acesso as tabelas.

UPDATE investment_recommendation_item SET user_id = NULL, deleted_at = coalesce(deleted_at, now());
UPDATE investment_recommendation SET user_id = NULL, deleted_at = coalesce(deleted_at, now());

REVOKE ALL ON investment_recommendation, investment_recommendation_item FROM financas_app;
REVOKE INSERT, UPDATE ON investment_recommendation, investment_recommendation_item FROM financas_system;
