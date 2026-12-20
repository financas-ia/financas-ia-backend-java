-- Fase 2, P2 (#65): webhook Pluggy robusto.
-- 1) webhook_event: ledger de eventos recebidos (idempotencia por event_id). Tabela so do sistema (ADR-010):
--    o webhook e publico e roda sem usuario; RLS ligado, policy e grants apenas para financas_system.
--    Nao guarda payload nem dado pessoal: so ids tecnicos da Pluggy, tipo e estado do processamento.
-- 2) tb_items: estado de desconexao pendente (falha na Pluggy durante a exclusao de conta) e contador de tentativas
--    do job de nova tentativa.

CREATE TABLE webhook_event (
    id             uuid                        NOT NULL,
    event_id       varchar(100)                NOT NULL,
    event_type     varchar(40)                 NOT NULL,
    pluggy_item_id varchar(100),
    status         varchar(12)                 NOT NULL,
    received_at    timestamp(6) with time zone NOT NULL,
    updated_at     timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_webhook_event PRIMARY KEY (id),
    CONSTRAINT uk_webhook_event_event_id UNIQUE (event_id),
    CONSTRAINT ck_webhook_event_status CHECK (status IN ('PROCESSING', 'DONE', 'FAILED'))
);

CREATE INDEX idx_webhook_event_received_at ON webhook_event (received_at);

ALTER TABLE webhook_event ENABLE ROW LEVEL SECURITY;

CREATE POLICY webhook_event_system ON webhook_event TO financas_system USING (true) WITH CHECK (true);

GRANT SELECT, INSERT, UPDATE, DELETE ON webhook_event TO financas_system;

ALTER TABLE tb_items
    ADD COLUMN disconnect_pending_at timestamp(6) with time zone,
    ADD COLUMN disconnect_attempts   integer NOT NULL DEFAULT 0;

CREATE INDEX idx_items_disconnect_pending ON tb_items (disconnect_pending_at) WHERE disconnect_pending_at IS NOT NULL;
