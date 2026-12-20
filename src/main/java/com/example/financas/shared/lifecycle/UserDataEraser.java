package com.example.financas.shared.lifecycle;

import java.util.UUID;

/**
 * Apaga os dados do usuario de um modulo na purga, depois da carencia. Chamado pelo job de anonimizacao em contexto de
 * sistema, DENTRO da transacao do usuario: falha (excecao) desfaz a purga daquele usuario, que e tentada de novo no
 * proximo ciclo. Deve ser idempotente e nao abrir contexto proprio. Ordem recomendada: transacoes, contas/itens,
 * categorias; a PII em {@code users} e anonimizada pelo job depois de todos os erasers.
 */
public interface UserDataEraser {

    void erase(UUID userId);
}
