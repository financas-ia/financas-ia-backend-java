package com.example.financas.report.service;

import com.example.financas.report.repository.ExpenseReportCategoryRepository;
import com.example.financas.report.repository.ExpenseReportRepository;
import com.example.financas.shared.lifecycle.UserDataEraser;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Purga os fechamentos salvos do usuario, categorias primeiro; idempotente. */
@Component
public class ExpenseReportUserDataEraser implements UserDataEraser {

    private final ExpenseReportRepository reportRepository;
    private final ExpenseReportCategoryRepository categoryRepository;

    public ExpenseReportUserDataEraser(ExpenseReportRepository reportRepository,
                                       ExpenseReportCategoryRepository categoryRepository) {
        this.reportRepository = reportRepository;
        this.categoryRepository = categoryRepository;
    }

    @Override
    public void erase(UUID userId) {
        this.categoryRepository.deleteAllByUserId(userId);
        this.reportRepository.deleteAllByUserId(userId);
    }
}
