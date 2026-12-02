package com.csme.server.api;

import com.csme.server.application.SalesTeamService;
import com.csme.server.application.TradeService;
import com.csme.server.infrastructure.security.RequiresPermission;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.dto.TradeDtos.CancelRequest;
import com.csme.shared.dto.TradeDtos.ConvertRequest;
import com.csme.shared.dto.TradeDtos.DocumentDto;
import com.csme.shared.dto.TradeDtos.DocumentSummary;
import com.csme.shared.dto.TradeDtos.PaymentRequest;
import com.csme.shared.dto.TradeDtos.ReturnRequest;
import com.csme.shared.dto.TradeDtos.SalesTargetDto;
import com.csme.shared.dto.TradeDtos.SalespersonDto;
import com.csme.shared.dto.TradeDtos.SaveDocumentRequest;
import com.csme.shared.dto.TradeDtos.SaveSalesTargetRequest;
import com.csme.shared.dto.TradeDtos.TradeOverview;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SalesController {

    /** Vente comptoir : la facture et son encaissement. */
    public record CheckoutRequest(SaveDocumentRequest document, PaymentRequest payment) {
    }

    private final TradeService trade;
    private final SalesTeamService team;

    public SalesController(TradeService trade, SalesTeamService team) {
        this.trade = trade;
        this.team = team;
    }

    @RequiresPermission(module = ErpModule.SALES, action = Action.VIEW)
    @GetMapping(ApiRoutes.SALES_DOCUMENTS)
    public List<DocumentSummary> list(@RequestParam(required = false) String kind, @RequestParam(required = false) UUID customerId) {
        return trade.list(TradeService.SALE, kind, customerId);
    }

    @RequiresPermission(module = ErpModule.SALES, action = Action.VIEW)
    @GetMapping(ApiRoutes.SALES_DOCUMENTS + "/{id}")
    public DocumentDto get(@PathVariable UUID id) {
        return trade.get(TradeService.SALE, id);
    }

    @RequiresPermission(module = ErpModule.SALES, action = Action.VIEW)
    @GetMapping(ApiRoutes.SALES_OVERVIEW)
    public TradeOverview overview() {
        return trade.overview(TradeService.SALE);
    }

    @RequiresPermission(module = ErpModule.SALES, action = Action.CREATE)
    @PostMapping(ApiRoutes.SALES_DOCUMENTS)
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentDto create(@RequestBody SaveDocumentRequest request) {
        return trade.create(TradeService.SALE, request);
    }

    @RequiresPermission(module = ErpModule.SALES, action = Action.UPDATE)
    @PutMapping(ApiRoutes.SALES_DOCUMENTS + "/{id}")
    public DocumentDto update(@PathVariable UUID id, @RequestBody SaveDocumentRequest request) {
        return trade.update(TradeService.SALE, id, request);
    }

    @RequiresPermission(module = ErpModule.SALES, action = Action.VALIDATE)
    @PostMapping(ApiRoutes.SALES_DOCUMENTS + "/{id}/validate")
    public DocumentDto validate(@PathVariable UUID id) {
        return trade.validate(TradeService.SALE, id);
    }

    @RequiresPermission(module = ErpModule.SALES, action = Action.CREATE)
    @PostMapping(ApiRoutes.SALES_DOCUMENTS + "/{id}/convert")
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentDto convert(@PathVariable UUID id, @RequestBody ConvertRequest request) {
        return trade.convert(TradeService.SALE, id, request == null ? null : request.targetKind());
    }

    @RequiresPermission(module = ErpModule.SALES, action = Action.CANCEL)
    @PostMapping(ApiRoutes.SALES_DOCUMENTS + "/{id}/cancel")
    public DocumentDto cancel(@PathVariable UUID id, @RequestBody CancelRequest request) {
        return trade.cancel(TradeService.SALE, id, request);
    }

    @RequiresPermission(module = ErpModule.CASH, action = Action.CREATE)
    @PostMapping(ApiRoutes.SALES_DOCUMENTS + "/{id}/payments")
    public DocumentDto pay(@PathVariable UUID id, @RequestBody PaymentRequest request) {
        return trade.pay(TradeService.SALE, id, request);
    }

    @RequiresPermission(module = ErpModule.SALES, action = Action.CANCEL)
    @PostMapping(ApiRoutes.SALES_DOCUMENTS + "/{id}/returns")
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentDto returnGoods(@PathVariable UUID id, @RequestBody ReturnRequest request) {
        return trade.returnGoods(TradeService.SALE, id, request);
    }

    @RequiresPermission(module = ErpModule.CASH, action = Action.CREATE)
    @PostMapping(ApiRoutes.SALES_CHECKOUT)
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentDto checkout(@RequestBody CheckoutRequest request) {
        if (request == null || request.document() == null) {
            throw new com.csme.server.domain.error.ValidationException(java.util.Map.of("lines", "Ajoutez au moins une ligne."));
        }
        return trade.checkout(request.document(), request.payment());
    }

    @RequiresPermission(module = ErpModule.SALES, action = Action.VIEW)
    @GetMapping(ApiRoutes.SALESPEOPLE)
    public List<SalespersonDto> salespeople() {
        return team.salespeople();
    }

    @RequiresPermission(module = ErpModule.SALES, action = Action.VIEW)
    @GetMapping(ApiRoutes.SALES_TARGETS)
    public List<SalesTargetDto> targets(@RequestParam(required = false) LocalDate month) {
        return team.targets(month);
    }

    @RequiresPermission(module = ErpModule.SALES, action = Action.UPDATE)
    @PostMapping(ApiRoutes.SALES_TARGETS)
    public List<SalesTargetDto> saveTarget(@RequestBody SaveSalesTargetRequest request) {
        return team.saveTarget(request);
    }
}
