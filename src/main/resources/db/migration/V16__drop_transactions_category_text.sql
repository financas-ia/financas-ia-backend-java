-- V16: remove a coluna texto "category" de tb_transactions (ADR-013).
-- A categoria passa a vir somente de category (category_id, backfill feito na V11).
ALTER TABLE tb_transactions DROP COLUMN category;
