# ADR-015: Dois agentes de IA isolados no mesmo monólito

## Status
Aceito

## Contexto
O chat (RF-09) responde sobre contas, gastos e orçamento e é proibido de indicar investimentos. A plataforma precisa de um segundo agente, só de investimentos, sem que os dados e o histórico de um cheguem ao outro. A memória do chat no Redis usava uma chave única por usuário (`user:<uuid>`), então reaproveitar o `ChatService` misturaria as conversas.

O backend roda em uma instância gratuita, com uma chave do Gemini para todos os usos de IA.

## Alternativas

| Alternativa | Avaliação |
|---|---|
| A. Copiar o `ChatService` | Descartada: duplica limite de uso, validação e tratamento de falha, e uma correção pode não chegar às duas cópias |
| **B. Dois serviços no monólito, com a mecânica comum extraída** | **Escolhida** |
| C. Framework genérico de agentes, com roteador | Descartada: abstração sem uso com dois agentes; o roteador gasta uma chamada a mais ao modelo e cria um ponto de mistura |
| D. Serviço separado | Descartada: mais um serviço para implantar e autenticar, contra o motivo da ADR-007 |

## Decisão
1. Cada agente tem rota, serviço, prompt e fonte de dados próprios: `/ia/chat` (contas) e `/ia/investments/chat` (investimentos). A rota define o agente; não há roteamento automático.
2. `AiAgent` reúne o que separa os agentes: prefixo da memória (`user:` e `invest:`), bucket do limite de uso e tag da métrica `ai.call`. A purga da conta percorre todos os valores, então um agente novo entra nela sem outra alteração.
3. `AgentChatRunner` concentra só a mecânica comum: limite de uso, validação da mensagem e chamada ao Gemini. Ele não conhece dados financeiros.
4. O agente de investimentos não recebe contas, transações, orçamento nem categorias. O de contas não recebe posições, perfil nem recomendações. Pergunta do outro domínio não é respondida: o prompt manda indicar o outro agente.
5. O agente não recomenda investimentos (revisto em 27/12/2026; antes havia uma recomendação decidida pelo backend). O Java calcula a análise da carteira, e o modelo só explica; texto que diga o que comprar, vender ou mudar é descartado. Preço, taxa e data são buscados e calculados pelo backend, nunca inventados pelo modelo. No chat (revisto em 29/12/2026), o backend põe esses valores no contexto e o modelo pode repeti-los, com data e fonte; o filtro confere os códigos de ativo, mas **não confere se os números foram copiados certo**. O plano está em `docs/specs/agente-de-investimentos.md` e `docs/specs/dados-no-chat-de-investimentos.md`.
6. A memória passa a ser apagada por completo (`FullClearChatMemoryRepository`): o repositório do Spring AI 2.0.0 remove no máximo 10 mensagens por chamada.

## Consequências
- O isolamento de memória, limite, limpeza e dados é garantido por código e coberto por testes nos dois sentidos. A recusa de assuntos do outro domínio depende de o modelo obedecer ao prompt, o que testes com mock não provam.
- O histórico existente do assistente de contas é preservado, porque a chave dele não mudou.
- Os agentes dividem as 8 threads do `AiCallExecutor` e a cota do Gemini. Um pode deixar o outro indisponível; acompanhe `ai.call` com `outcome=saturated`.
- O prefixo de memória de um agente publicado não pode mudar sem migrar ou apagar o histórico antigo.

## Relação com outras ADRs
- **ADR-003:** a decisão 1 (chatbot no backend Java, via Spring AI) continua válida e passa a cobrir os dois agentes.
- **ADR-007:** mantém o motivo de não criar um segundo serviço para IA.
- **ADR-010:** as tabelas das próximas fases seguem RLS, policies e grants.
