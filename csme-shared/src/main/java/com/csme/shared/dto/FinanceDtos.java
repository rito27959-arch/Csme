package com.csme.shared.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Comptabilité (plan, écritures, grand livre, balance, états) et finances (dépenses, budgets, échéancier). */
public final class FinanceDtos {

    private FinanceDtos() {
    }

    /** {@code type} : ASSET, LIABILITY, EQUITY, INCOME, EXPENSE. */
    public record AccountDto(UUID id, String code, String name, String type, boolean active, BigDecimal debit,
                             BigDecimal credit, BigDecimal balance) {
    }

    public record SaveAccountRequest(String code, String name, String type) {
    }

    public record EntryLineDto(String accountCode, String accountName, String label, BigDecimal debit, BigDecimal credit,
                               String partner) {
    }

    public record EntryDto(UUID id, String journal, String number, LocalDate date, String label, String reference,
                           String sourceType, boolean reversal, String userEmail, BigDecimal amount, List<EntryLineDto> lines,
                           Instant createdAt) {
    }

    public record EntryLineInput(String accountCode, String label, BigDecimal debit, BigDecimal credit) {
    }

    /** Écriture manuelle (opérations diverses), obligatoirement équilibrée. */
    public record ManualEntryRequest(String journal, LocalDate date, String label, String reference, List<EntryLineInput> lines) {
    }

    public record LedgerLine(LocalDate date, String number, String label, BigDecimal debit, BigDecimal credit,
                             BigDecimal runningBalance) {
    }

    public record TrialBalanceLine(String code, String name, String type, BigDecimal debit, BigDecimal credit,
                                   BigDecimal balanceDebit, BigDecimal balanceCredit) {
    }

    public record StatementLine(String code, String name, BigDecimal amount) {
    }

    /** Compte de résultat (produits − charges) et bilan simplifié (actif / passif) sur une période. */
    public record Statements(LocalDate from, LocalDate to, List<StatementLine> income, List<StatementLine> expenses,
                             BigDecimal totalIncome, BigDecimal totalExpenses, BigDecimal result, List<StatementLine> assets,
                             List<StatementLine> liabilities, BigDecimal totalAssets, BigDecimal totalLiabilities) {
    }

    public record PeriodDto(LocalDate period, boolean closed, Instant closedAt, String closedBy, long entries) {
    }

    public record ExpenseDto(UUID id, String number, LocalDate spentOn, String category, String accountCode, String label,
                             BigDecimal amount, String method, String supplierName, String reference, String userEmail) {
    }

    /** Dépense payée immédiatement (caisse, banque ou mobile money). */
    public record ExpenseRequest(LocalDate spentOn, String category, String label, BigDecimal amount, UUID methodId,
                                 UUID supplierId, String reference, UUID cashRegisterId, UUID bankAccountId) {
    }

    public record ExpenseCategory(String name, String accountCode) {
    }

    public record BudgetDto(UUID id, int year, String category, BigDecimal amount, BigDecimal spent, BigDecimal remaining) {
    }

    public record SaveBudgetRequest(int year, String category, BigDecimal amount) {
    }

    /** Créance ou dette en retard, par tranche d'ancienneté. */
    public record AgingLine(UUID partnerId, String partnerName, BigDecimal notDue, BigDecimal days30, BigDecimal days60,
                            BigDecimal days90, BigDecimal over90, BigDecimal total) {
    }

    public record FinanceOverview(BigDecimal cash, BigDecimal bank, BigDecimal mobileMoney, BigDecimal receivables,
                                  BigDecimal payables, BigDecimal incomeThisMonth, BigDecimal expensesThisMonth,
                                  List<MonthAmount> cashFlow) {
    }

    public record MonthAmount(String month, BigDecimal inflow, BigDecimal outflow) {
    }
}
