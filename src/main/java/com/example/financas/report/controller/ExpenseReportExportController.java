package com.example.financas.report.controller;

import com.example.financas.report.service.ExpenseReportExportService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/reports/expenses")
@Tag(name = "Relatório de gastos e ganhos", description = "Relatório mensal do usuário autenticado")
public class ExpenseReportExportController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ExpenseReportExportService exportService;

    public ExpenseReportExportController(ExpenseReportExportService exportService) {
        this.exportService = exportService;
    }

    @GetMapping("/export")
    @Operation(summary = "Baixa a planilha CSV de gastos e ganhos do mês",
            description = "Devolve os lançamentos do usuário autenticado que formam a despesa e a receita do mês " +
                    "(month no formato yyyy-MM; ausente significa o mês atual). Arquivo em UTF-8 com BOM, " +
                    "separador ';' e vírgula decimal. Sai sempre dos lançamentos atuais: quando o fechamento " +
                    "salvo do mês está com outdated=true, pode não bater com ele")
    @ApiResponse(responseCode = "200", description = "Planilha gerada", content = @Content(mediaType = "text/csv"))
    @ApiResponse(responseCode = "400", description = "Mês inválido ou lançamentos acima do limite da exportação")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<byte[]> export(@RequestParam(required = false) String month,
                                         @AuthenticationPrincipal User user) {
        ExpenseReportExportService.ExportFile file = exportService.export(month, user);
        return ResponseEntity.ok()
                .contentType(CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.filename()).build().toString())
                .body(file.content());
    }
}
