-- Conexoes que ja existiam importaram so a primeira pagina de lancamentos por conta (#201): a proxima sincronizacao
-- refaz a carga completa uma vez. Conexao nova comeca em false, pois a primeira carga ja e completa.
-- So coluna: RLS e grants da tabela nao mudam.
ALTER TABLE tb_items
    ADD COLUMN full_sync_required boolean NOT NULL DEFAULT true;
ALTER TABLE tb_items
    ALTER COLUMN full_sync_required SET DEFAULT false;
