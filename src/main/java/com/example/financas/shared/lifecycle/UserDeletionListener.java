package com.example.financas.shared.lifecycle;

import java.util.UUID;

/**
 * Efeitos imediatos do pedido de exclusao de conta (ponto de extensao dos modulos de dados do usuario).
 * Chamado depois que o bloqueio e a revogacao de sessoes ja foram gravados, FORA de transacao e sem contexto de RLS
 * garantido: a implementacao abre o proprio {@code UserContext.runAs}/{@code SystemContext} e as proprias transacoes.
 * Falha (excecao) e registrada e nao desfaz a exclusao; a implementacao deve ser reprocessavel (ex.: marcar pendente).
 * Exemplo: trilha Pluggy desconecta os itens do usuario. O historico (contas e transacoes) e mantido ate a purga.
 */
public interface UserDeletionListener {

    void onDeletionRequested(UUID userId);
}
