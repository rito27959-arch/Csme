package com.csme.server.api;

import com.csme.server.application.PaymentMethodService;
import com.csme.server.application.TreasuryService;
import com.csme.server.infrastructure.security.AuthenticatedOnly;
import com.csme.server.infrastructure.security.RequiresPermission;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.dto.CashDtos.BankAccountDto;
import com.csme.shared.dto.CashDtos.BankTransactionDto;
import com.csme.shared.dto.CashDtos.BankTransactionRequest;
import com.csme.shared.dto.CashDtos.CashOperationDto;
import com.csme.shared.dto.CashDtos.CashOperationRequest;
import com.csme.shared.dto.CashDtos.CashRegisterDto;
import com.csme.shared.dto.CashDtos.CashSessionDto;
import com.csme.shared.dto.CashDtos.CloseSessionRequest;
import com.csme.shared.dto.CashDtos.OpenSessionRequest;
import com.csme.shared.dto.CashDtos.ReconcileRequest;
import com.csme.shared.dto.CashDtos.SaveBankAccountRequest;
import com.csme.shared.dto.CashDtos.SaveCashRegisterRequest;
import com.csme.shared.dto.CompanyDtos.SetActiveRequest;
import com.csme.shared.dto.TradeDtos.PaymentMethodDto;
import com.csme.shared.dto.TradeDtos.SavePaymentMethodRequest;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TreasuryController {

    private final TreasuryService treasury;
    private final PaymentMethodService methods;

    public TreasuryController(TreasuryService treasury, PaymentMethodService methods) {
        this.treasury = treasury;
        this.methods = methods;
    }

    @AuthenticatedOnly
    @GetMapping(ApiRoutes.PAYMENT_METHODS)
    public List<PaymentMethodDto> methods() {
        return methods.list();
    }

    @RequiresPermission(module = ErpModule.SETTINGS, action = Action.UPDATE)
    @PostMapping(ApiRoutes.PAYMENT_METHODS)
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentMethodDto createMethod(@RequestBody SavePaymentMethodRequest request) {
        return methods.create(request);
    }

    @RequiresPermission(module = ErpModule.SETTINGS, action = Action.UPDATE)
    @PatchMapping(ApiRoutes.PAYMENT_METHODS + "/{id}/active")
    public PaymentMethodDto setMethodActive(@PathVariable UUID id, @RequestBody SetActiveRequest request) {
        return methods.setActive(id, request != null && request.active());
    }

    @RequiresPermission(module = ErpModule.CASH, action = Action.VIEW)
    @GetMapping(ApiRoutes.CASH_REGISTERS)
    public List<CashRegisterDto> registers() {
        return treasury.registers();
    }

    @RequiresPermission(module = ErpModule.CASH, action = Action.UPDATE)
    @PostMapping(ApiRoutes.CASH_REGISTERS)
    @ResponseStatus(HttpStatus.CREATED)
    public CashRegisterDto createRegister(@RequestBody SaveCashRegisterRequest request) {
        return treasury.createRegister(request);
    }

    @RequiresPermission(module = ErpModule.CASH, action = Action.CREATE)
    @PostMapping(ApiRoutes.CASH_REGISTERS + "/{id}/open")
    @ResponseStatus(HttpStatus.CREATED)
    public CashSessionDto open(@PathVariable UUID id, @RequestBody OpenSessionRequest request) {
        return treasury.open(id, request);
    }

    @RequiresPermission(module = ErpModule.CASH, action = Action.CREATE)
    @PostMapping(ApiRoutes.CASH_REGISTERS + "/{id}/operations")
    @ResponseStatus(HttpStatus.CREATED)
    public CashOperationDto operation(@PathVariable UUID id, @RequestBody CashOperationRequest request) {
        return treasury.manualOperation(id, request);
    }

    @RequiresPermission(module = ErpModule.CASH, action = Action.VIEW)
    @GetMapping(ApiRoutes.CASH_SESSIONS)
    public List<CashSessionDto> sessions(@RequestParam(required = false) UUID registerId) {
        return treasury.sessions(registerId);
    }

    @RequiresPermission(module = ErpModule.CASH, action = Action.VIEW)
    @GetMapping(ApiRoutes.CASH_SESSIONS + "/{id}")
    public CashSessionDto session(@PathVariable UUID id) {
        return treasury.session(id);
    }

    @RequiresPermission(module = ErpModule.CASH, action = Action.VIEW)
    @GetMapping(ApiRoutes.CASH_SESSIONS + "/{id}/operations")
    public List<CashOperationDto> operations(@PathVariable UUID id) {
        return treasury.operations(id);
    }

    @RequiresPermission(module = ErpModule.CASH, action = Action.VALIDATE)
    @PostMapping(ApiRoutes.CASH_SESSIONS + "/{id}/close")
    public CashSessionDto close(@PathVariable UUID id, @RequestBody CloseSessionRequest request) {
        return treasury.close(id, request);
    }

    @RequiresPermission(module = ErpModule.FINANCE, action = Action.VIEW)
    @GetMapping(ApiRoutes.BANK_ACCOUNTS)
    public List<BankAccountDto> bankAccounts() {
        return treasury.bankAccounts();
    }

    @RequiresPermission(module = ErpModule.FINANCE, action = Action.UPDATE)
    @PostMapping(ApiRoutes.BANK_ACCOUNTS)
    @ResponseStatus(HttpStatus.CREATED)
    public BankAccountDto createBankAccount(@RequestBody SaveBankAccountRequest request) {
        return treasury.createBankAccount(request);
    }

    @RequiresPermission(module = ErpModule.FINANCE, action = Action.VIEW)
    @GetMapping(ApiRoutes.BANK_ACCOUNTS + "/{id}/transactions")
    public List<BankTransactionDto> transactions(@PathVariable UUID id) {
        return treasury.bankTransactions(id);
    }

    @RequiresPermission(module = ErpModule.FINANCE, action = Action.CREATE)
    @PostMapping(ApiRoutes.BANK_ACCOUNTS + "/{id}/transactions")
    @ResponseStatus(HttpStatus.CREATED)
    public BankTransactionDto addTransaction(@PathVariable UUID id, @RequestBody BankTransactionRequest request) {
        return treasury.addBankTransaction(id, request);
    }

    @RequiresPermission(module = ErpModule.FINANCE, action = Action.VALIDATE)
    @PostMapping(ApiRoutes.BANK_ACCOUNTS + "/{id}/reconcile")
    public BankAccountDto reconcile(@PathVariable UUID id, @RequestBody ReconcileRequest request) {
        return treasury.reconcile(id, request == null ? List.of() : request.transactionIds());
    }
}
