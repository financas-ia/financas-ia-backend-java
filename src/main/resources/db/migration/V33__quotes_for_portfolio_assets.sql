-- As cotacoes passam a ser dos ativos que estao nas carteiras, e nao de uma lista fixa. investment_asset so tinha os 20
-- codigos inseridos pela V30, sem dado de usuario.

ALTER TABLE asset_quote DROP CONSTRAINT fk_asset_quote_asset_code;
DROP TABLE investment_asset;
