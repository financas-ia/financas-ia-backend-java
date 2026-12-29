package com.example.financas.config.db;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Teste de arquitetura (ADR-010): so as classes desta lista fixa podem chamar {@code SystemContext}.
 * Usar o papel de sistema em outro lugar e uma decisao de seguranca: exige acrescentar a classe aqui, no mesmo PR.
 * <p>
 * A lista ja contem, por nome, classes de outras trilhas que podem ainda nao existir na arvore
 * ({@code AuthAttemptService}, {@code AuthAttemptCleanupJob}, {@code RefreshTokenCleanupJob}) e as do bloco J-b
 * (webhook e jobs). O teste so exige que quem usa {@code SystemContext} esteja na lista, nao que todas as da lista existam.
 * Sem ArchUnit no projeto: a verificacao varre o codigo-fonte de {@code src/main/java}.
 */
class SystemContextCallersTest {

    private static final Path MAIN = Path.of("src", "main", "java");

    /** Nome simples da classe -> reason(s) esperado(s). */
    static final Set<String> ALLOWED_CALLERS = Set.of(
            // bloco J-a: auth e cadastro
            "AuthorizationService",   // auth:load-user
            "AuthService",            // auth:login, auth:refresh, auth:forgot-password, auth:reset-password
            "EmailVerificationService", // auth:verify-email, auth:resend-verification (#158)
            "UserService",            // auth:signup
            // trilha de auth (limitador e refresh tokens)
            "AuthAttemptService",     // auth:rate-limit
            "AuthAttemptCleanupJob",  // job:auth-attempts-cleanup
            "RefreshTokenCleanupJob", // job:refresh-token-cleanup
            // bloco J-b: webhook e jobs de budget
            "PluggyService",          // pluggy:webhook-lookup (passo 1; o passo 2 usa UserContext.runAs)
            "BudgetService",          // job:budget-monthly, job:budget-daily
            "AccountSecurityService",  // auth:email-unique (troca de e-mail autenticada)
            // trilha de conta (#67): exclusao com carencia
            "AccountDeletionService",   // account:deletion-request
            "UserStatusService",        // account:status-change (#134)
            "AccountAnonymizationJob",  // job:account-anonymization
            // fase 2, P2: webhook robusto e nova tentativa de desconexao
            "PluggyWebhookService",     // pluggy:webhook-receive
            "PluggyDisconnectRetryJob", // job:pluggy-disconnect-retry
            // fase 3, I2: insights mensais
            "InsightJob",               // job:insights-monthly
            // fechamento mensal do relatorio de gastos e ganhos
            "ExpenseReportJob",         // job:expense-report-closing
            // agente de investimentos, fase 3: indicadores sem dado de usuario
            "EconomicIndicatorService", // market:indicators-read, market:indicators-save
            "QuoteRefreshService",      // market:quotes-refresh, market:quotes-on-demand
            "MarketCatalogService",     // market:catalog-refresh
            "AssetHistoryService"       // market:history-reserve, market:history-fetch
    );

    /** Classes de J-a que precisam usar o contexto (garante que a adocao nao foi desfeita sem querer). */
    private static final Set<String> MUST_USE = Set.of("AuthorizationService", "AuthService", "UserService", "PluggyService", "BudgetService");

    private static final Pattern CALL = Pattern.compile("\\b(SystemContext\\s*(\\.|::)\\s*run|UserContext\\s*(\\.|::)\\s*runAs)\\b");
    private static final Pattern SYSTEM_CALL = Pattern.compile("\\bSystemContext\\s*(\\.|::)\\s*run\\b");
    private static final Pattern STATIC_IMPORT = Pattern.compile("import\\s+static\\s+[\\w.]*\\b(SystemContext|UserContext)\\b");
    private static final Pattern TRANSACTIONAL = Pattern.compile("@Transactional\\b");
    private static final Pattern CLASS_DECL = Pattern.compile("\\b(class|record|interface|enum)\\s+\\w+");
    private static final Pattern METHOD_SIG = Pattern.compile(
            "^\\s*[\\w<>\\[\\],.? ]+\\s\\w+\\s*\\([^;{]*\\)\\s*(throws[^{]*)?\\{\\s*$");

    @Test
    void systemContext_onlyAllowedClassesCallIt() throws IOException {
        Set<String> unexpected = new TreeSet<>(findCallers(SYSTEM_CALL));
        unexpected.removeAll(ALLOWED_CALLERS);
        assertTrue(unexpected.isEmpty(),
                "Classes fora da lista fixa chamam SystemContext (acrescente-as a ALLOWED_CALLERS se for intencional): " + unexpected);
    }

    @Test
    void systemContext_authAndSignupServicesUseIt() throws IOException {
        Set<String> missing = new TreeSet<>(MUST_USE);
        missing.removeAll(findCallers(SYSTEM_CALL));
        assertEquals(Set.of(), missing, "Servicos de auth/cadastro deveriam usar SystemContext");
    }

    @Test
    void contexts_noStaticImportsOutsideConfigDb() throws IOException {
        Set<String> offenders = new TreeSet<>();
        for (Path f : mainFiles()) {
            if (STATIC_IMPORT.matcher(stripComments(Files.readString(f))).find()) {
                offenders.add(f.getFileName().toString());
            }
        }
        assertTrue(offenders.isEmpty(), "import static de SystemContext/UserContext e proibido (burla a lista fixa): " + offenders);
    }

    @Test
    void contexts_callersAreNotTransactional() throws IOException {
        Set<String> offenders = new TreeSet<>();
        for (Path f : mainFiles()) {
            String code = stripComments(Files.readString(f));
            if (!CALL.matcher(code).find()) {
                continue;
            }
            String[] lines = code.split("\\R");
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                boolean classLevel = CLASS_DECL.matcher(line).find() && !line.contains("(") && annotatedAbove(lines, i);
                boolean method = METHOD_SIG.matcher(line).matches() && annotatedAbove(lines, i)
                        && CALL.matcher(methodBody(lines, i)).find();
                if (classLevel || method) {
                    offenders.add(f.getFileName() + ":" + (i + 1));
                }
            }
        }
        assertTrue(offenders.isEmpty(),
                "Classe ou metodo com @Transactional chama SystemContext/UserContext (abra a transacao dentro do bloco): " + offenders);
    }

    /** Anotacao @Transactional nas linhas imediatamente acima (ou na propria linha) da assinatura. */
    private static boolean annotatedAbove(String[] lines, int index) {
        if (TRANSACTIONAL.matcher(lines[index]).find()) {
            return true;
        }
        for (int i = index - 1; i >= 0; i--) {
            String t = lines[i].trim();
            if (t.startsWith("@")) {
                if (TRANSACTIONAL.matcher(t).find()) {
                    return true;
                }
            } else if (!t.isEmpty()) {
                return false;
            }
        }
        return false;
    }

    /** Corpo do metodo que comeca na linha da assinatura, por contagem de chaves. */
    private static String methodBody(String[] lines, int start) {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        for (int i = start; i < lines.length; i++) {
            sb.append(lines[i]).append('\n');
            for (char c : lines[i].toCharArray()) {
                if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                }
            }
            if (depth <= 0) {
                break;
            }
        }
        return sb.toString();
    }

    private static String stripComments(String src) {
        return src.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", "");
    }

    private static java.util.List<Path> mainFiles() throws IOException {
        Path contextPackage = MAIN.resolve(Path.of("com", "example", "financas", "config", "db"));
        try (Stream<Path> files = Files.walk(MAIN)) {
            return files
                    .filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.startsWith(contextPackage))
                    .toList();
        }
    }

    private static Set<String> findCallers(Pattern pattern) throws IOException {
        Set<String> result = new TreeSet<>();
        for (Path f : mainFiles()) {
            if (pattern.matcher(stripComments(Files.readString(f))).find()) {
                result.add(f.getFileName().toString().replace(".java", ""));
            }
        }
        return result;
    }
}
