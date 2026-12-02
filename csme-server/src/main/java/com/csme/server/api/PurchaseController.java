package com.csme.server.api;

import com.csme.server.application.TradeService;
import com.csme.server.infrastructure.security.RequiresPermission;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.dto.TradeDtos.CancelRequest;
import com.csme.shared.dto.TradeDtos.ConvertRequest;
import com.csme.shared.dto.TradeDtos.DocumentDto;
import com.csme.shared.dto.TradeDtos.DocumentSummary;
import com.csme.shared.dto.TradeDtos.PaymentRequest;
import com.csme.shared.dto.TradeDtos.ReceiveRequest;
import com.csme.shared.dto.TradeDtos.ReturnRequest;
import com.csme.shared.dto.TradeDtos.SaveDocumentRequest;
import com.csme.shared.dto.TradeDtos.TradeOverview;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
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
public class PurchaseController {

    private final TradeService trade;

    public PurchaseController(TradeService trade) {
        this.trade = trade;
    }

    @RequiresPermission(module = ErpModule.PURCHASES, action = Action.VIEW)
    @GetMapping(ApiRoutes.PURCHASE_DOCUMENTS)
    public List<DocumentSummary> list(@RequestParam(required = false) String kind, @RequestParam(required = false) UUID supplierId) {
        return trade.list(TradeService.PURCHASE, kind, supplierId);
    }

    @RequiresPermission(module = ErpModule.PURCHASES, action = Action.VIEW)
    @GetMapping(ApiRoutes.PURCHASE_DOCUMENTS + "/{id}")
    public DocumentDto get(@PathVariable UUID id) {
        return trade.get(TradeService.PURCHASE, id);
    }

    @RequiresPermission(module = ErpModule.PURCHASES, action = Action.VIEW)
    @GetMapping(ApiRoutes.PURCHASES_OVERVIEW)
    public TradeOverview overview() {
        return trade.overview(TradeService.PURCHASE);
    }

    @RequiresPermission(module = ErpModule.PURCHASES, action = Action.CREATE)
    @PostMapping(ApiRoutes.PURCHASE_DOCUMENTS)
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentDto create(@RequestBody SaveDocumentRequest request) {
        return trade.create(TradeService.PURCHASE, request);
    }

    @RequiresPermission(module = ErpModule.PURCHASES, action = Action.UPDATE)
    @PutMapping(ApiRoutes.PURCHASE_DOCUMENTS + "/{id}")
    public DocumentDto update(@PathVariable UUID id, @RequestBody SaveDocumentRequest request) {
        return trade.update(TradeService.PURCHASE, id, request);
    }

    @RequiresPermission(module = ErpModule.PURCHASES, action = Action.VALIDATE)
    @PostMapping(ApiRoutes.PURCHASE_DOCUMENTS + "/{id}/validate")
    public DocumentDto validate(@PathVariable UUID id) {
        return trade.validate(TradeService.PURCHASE, id);
    }

    @RequiresPermission(module = ErpModule.PURCHASES, action = Action.CREATE)
    @PostMapping(ApiRoutes.PURCHASE_DOCUMENTS + "/{id}/convert")
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentDto convert(@PathVariable UUID id, @RequestBody ConvertRequest request) {
        return trade.convert(TradeService.PURCHASE, id, request == null ? null : request.targetKind());
    }

    @RequiresPermission(module = ErpModule.PURCHASES, action = Action.CANCEL)
    @PostMapping(ApiRoutes.PURCHASE_DOCUMENTS + "/{id}/cancel")
    public DocumentDto cancel(@PathVariable UUID id, @RequestBody CancelRequest request) {
        return trade.cancel(TradeService.PURCHASE, id, request);
    }

    @RequiresPermission(module = ErpModule.STOCK, action = Action.CREATE)
    @PostMapping(ApiRoutes.PURCHASE_DOCUMENTS + "/{id}/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentDto receive(@PathVariable UUID id, @RequestBody ReceiveRequest request) {
        return trade.receive(id, request);
    }

    @RequiresPermission(module = ErpModule.FINANCE, action = Action.CREATE)
    @PostMapping(ApiRoutes.PURCHASE_DOCUMENTS + "/{id}/payments")
    public DocumentDto pay(@PathVariable UUID id, @RequestBody PaymentRequest request) {
        return trade.pay(TradeService.PURCHASE, id, request);
    }

    @RequiresPermission(module = ErpModule.PURCHASES, action = Action.CANCEL)
    @PostMapping(ApiRoutes.PURCHASE_DOCUMENTS + "/{id}/returns")
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentDto returnGoods(@PathVariable UUID id, @RequestBody ReturnRequest request) {
        return trade.returnGoods(TradeService.PURCHASE, id, request);
    }
}
