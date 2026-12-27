package com.example.financas.report.service;

import com.example.financas.pluggy.domain.entity.TransactionSource;
import com.example.financas.report.domain.dto.ReportExportRowDTO;
import com.example.financas.report.repository.ExpenseReportExportRepository;
import com.example.financas.shared.csv.CsvWriter;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Planilha CSV dos lancamentos que formam a despesa e a receita de um mes, sempre do usuario autenticado. */
@Service
public class ExpenseReportExportService {

    private static final Logger log = LoggerFactory.getLogger(ExpenseReportExportService.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final ExpenseReportExportRepository repository;
    private final Clock clock;
    private final int maxRows;

    public ExpenseReportExportService(ExpenseReportExportRepository repository,
                                      Clock clock,
                                      @Value("${financas.reports.export.max-rows:10000}") int maxRows) {
        if (maxRows < 1 || maxRows == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("financas.reports.export.max-rows deve ser positivo e menor que "
                    + Integer.MAX_VALUE);
        }
        this.repository = repository;
        this.clock = clock;
        this.maxRows = maxRows;
    }

    /** Arquivo completo, montado em memoria. */
    public record ExportFile(String filename, byte[] content) {
    }

    /** A consulta e a escrita ficam na mesma thread e transacao, para o RLS enxergar o usuario. */
    @Transactional(readOnly = true)
    public ExportFile export(String month, User user) {
        ReportPeriod period = ReportPeriod.parse(month, clock);
        // Uma linha alem do limite basta para recusar sem cortar o arquivo.
        List<ReportExportRowDTO> rows = repository.findExportRows(
                user.getId(), period.start(), period.end(), PageRequest.of(0, maxRows + 1));
        if (rows.size() > maxRows) {
            throw new BadRequestException("O mês tem mais de " + maxRows
                    + " lançamentos, acima do limite da exportação");
        }

        CsvWriter csv = new CsvWriter()
                .row("Data", "Tipo", "Descrição", "Categoria", "Conta", "Instituição", "Origem", "Valor");
        rows.forEach(row -> write(csv, row));

        log.info("Relatorio exportado: month={} rows={}", period.month(), rows.size());
        return new ExportFile("gastos-e-ganhos-" + period.month() + ".csv", csv.toBytes());
    }

    private static void write(CsvWriter csv, ReportExportRowDTO row) {
        csv.row(
                DATE.format(row.date().atZoneSameInstant(ReportPeriod.SAO_PAULO)),
                row.expense() ? "Gasto" : "Ganho",
                CsvWriter.text(row.description()),
                CsvWriter.text(row.category()),
                CsvWriter.text(row.account()),
                CsvWriter.text(row.institution()),
                row.source() == TransactionSource.MANUAL ? "Manual" : "Open Finance",
                CsvWriter.money(row.amount()));
    }
}
