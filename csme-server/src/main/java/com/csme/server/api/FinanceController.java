package com.csme.server.api;

import com.csme.server.application.AccountingService;
import com.csme.server.application.FinanceService;
import com.csme.server.infrastructure.security.RequiresPermission;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.api.PageResponse;
import com.csme.shared.dto.FinanceDtos.AccountDto;
import com.csme.shared.dto.FinanceDtos.AgingLine;
import com.csme.shared.dto.FinanceDtos.BudgetDto;
import com.csme.shared.dto.FinanceDtos.EntryDto;
import com.csme.shared.dto.FinanceDtos.ExpenseCategory;
import com.csme.shared.dto.FinanceDtos.ExpenseDto;
import com.csme.shared.dto.FinanceDtos.ExpenseRequest;
import com.csme.shared.dto.FinanceDtos.FinanceOverview;
import com.csme.shared.dto.FinanceDtos.LedgerLine;
import com.csme.shared.dto.FinanceDtos.ManualEntryRequest;
import com.csme.shared.dto.FinanceDtos.PeriodDto;
import com.csme.shared.dto.FinanceDtos.SaveAccountRequest;
import com.csme.shared.dto.FinanceDtos.SaveBudgetRequest;
import com.csme.shared.dto.FinanceDtos.Statements;
import com.csme.shared.dto.FinanceDtos.TrialBalanceLine;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FinanceController {

    public record ClosePeriodRequest(LocalDate period) {
    }

    private final AccountingService accounting;
    private final FinanceService finance;

    public FinanceController(AccountingService accounting, FinanceService finance) {
        this.accounting = accounting;
        this.finance = finance;
    }

    // Comptabilité -------------------------------------------------------------------------
    @RequiresPermission(module = ErpModule.ACCOUNTING, action = Action.VIEW)
    @GetMapping(ApiRoutes.ACCOUNTS)
    public List<AccountDto> accounts() {
        return accounting.accounts();
    }

    @RequiresPermission(module = ErpModule.ACCOUNTING, action = Action.UPDATE)
    @PostMapping(ApiRoutes.ACCOUNTS)
    @ResponseStatus(HttpStatus.CREATED)
    public AccountDto createAccount(@RequestBody SaveAccountRequest request) {
        return accounting.createAccount(request);
    }

    @RequiresPermission(module = ErpModule.ACCOUNTING, action = Action.VIEW)
    @GetMapping(ApiRoutes.ENTRIES)
    public PageResponse<EntryDto> entries(@RequestParam(required = false) String journal,
                                          @RequestParam(required = false) LocalDate from,
                                          @RequestParam(required = false) LocalDate to,
                                          @RequestParam(required = false) String q,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "50") int size) {
        return accounting.entries(journal, from, to, q, page, size);
    }

    @RequiresPermission(module = ErpModule.ACCOUNTING, action = Action.CREATE)
    @PostMapping(ApiRoutes.ENTRIES)
    @ResponseStatus(HttpStatus.CREATED)
    public EntryDto manualEntry(@RequestBody ManualEntryRequest request) {
        return accounting.manualEntry(request);
    }

    @RequiresPermission(module = ErpModule.ACCOUNTING, action = Action.VIEW)
    @GetMapping(ApiRoutes.LEDGER)
    public List<LedgerLine> ledger(@RequestParam String account, @RequestParam(required = false) LocalDate from,
                                   @RequestParam(required = false) LocalDate to) {
        return accounting.ledger(account, from, to);
    }

    @RequiresPermission(module = ErpModule.ACCOUNTING, action = Action.VIEW)
    @GetMapping(ApiRoutes.TRIAL_BALANCE)
    public List<TrialBalanceLine> trialBalance(@RequestParam(required = false) LocalDate from,
                                               @RequestParam(required = false) LocalDate to) {
        return accounting.trialBalance(from, to);
    }

    @RequiresPermission(module = ErpModule.ACCOUNTING, action = Action.VIEW)
    @GetMapping(ApiRoutes.STATEMENTS)
    public Statements statements(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        return accounting.statements(from, to);
    }

    @RequiresPermission(module = ErpModule.ACCOUNTING, action = Action.VIEW)
    @GetMapping(ApiRoutes.PERIODS)
    public List<PeriodDto> periods(@RequestParam(required = false) Integer year) {
        return accounting.periods(year == null ? LocalDate.now().getYear() : year);
    }

    @RequiresPermission(module = ErpModule.ACCOUNTING, action = Action.VALIDATE)
    @PostMapping(ApiRoutes.PERIODS + "/close")
    public List<PeriodDto> closePeriod(@RequestBody ClosePeriodRequest request) {
        return accounting.closePeriod(request == null ? null : request.period());
    }

    // Finances --------------------------------------------------------------------------------
    @RequiresPermission(module = ErpModule.FINANCE, action = Action.VIEW)
    @GetMapping(ApiRoutes.FINANCE_OVERVIEW)
    public FinanceOverview overview() {
        return finance.overview();
    }

    @RequiresPermission(module = ErpModule.FINANCE, action = Action.VIEW)
    @GetMapping(ApiRoutes.EXPENSES)
    public List<ExpenseDto> expenses(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        return finance.expenses(from, to);
    }

    @RequiresPermission(module = ErpModule.FINANCE, action = Action.CREATE)
    @PostMapping(ApiRoutes.EXPENSES)
    @ResponseStatus(HttpStatus.CREATED)
    public ExpenseDto recordExpense(@RequestBody ExpenseRequest request) {
        return finance.recordExpense(request);
    }

    @RequiresPermission(module = ErpModule.FINANCE, action = Action.VIEW)
    @GetMapping(ApiRoutes.EXPENSE_CATEGORIES)
    public List<ExpenseCategory> categories() {
        return FinanceService.CATEGORIES;
    }

    @RequiresPermission(module = ErpModule.FINANCE, action = Action.VIEW)
    @GetMapping(ApiRoutes.BUDGETS)
    public List<BudgetDto> budgets(@RequestParam(required = false) Integer year) {
        return finance.budgets(year == null ? LocalDate.now().getYear() : year);
    }

    @RequiresPermission(module = ErpModule.FINANCE, action = Action.UPDATE)
    @PostMapping(ApiRoutes.BUDGETS)
    public List<BudgetDto> saveBudget(@RequestBody SaveBudgetRequest request) {
        return finance.saveBudget(request);
    }

    @RequiresPermission(module = ErpModule.FINANCE, action = Action.VIEW)
    @GetMapping(ApiRoutes.AGING)
    public List<AgingLine> aging(@RequestParam(defaultValue = "SALE") String side) {
        return finance.aging("PURCHASE".equals(side) ? "PURCHASE" : "SALE");
    }
}
