package com.csme.server.api;

import com.csme.server.application.StockService;
import com.csme.server.infrastructure.security.RequiresPermission;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.api.PageResponse;
import com.csme.shared.dto.CompanyDtos.SetActiveRequest;
import com.csme.shared.dto.StockDtos.InventoryRequest;
import com.csme.shared.dto.StockDtos.InventoryResult;
import com.csme.shared.dto.StockDtos.MovementDto;
import com.csme.shared.dto.StockDtos.SaveWarehouseRequest;
import com.csme.shared.dto.StockDtos.StockLevelDto;
import com.csme.shared.dto.StockDtos.StockOperationRequest;
import com.csme.shared.dto.StockDtos.StockOverview;
import com.csme.shared.dto.StockDtos.TransferRequest;
import com.csme.shared.dto.StockDtos.WarehouseDto;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class StockController {

    private final StockService stock;

    public StockController(StockService stock) {
        this.stock = stock;
    }

    @RequiresPermission(module = ErpModule.STOCK, action = Action.VIEW)
    @GetMapping(ApiRoutes.WAREHOUSES)
    public List<WarehouseDto> warehouses() {
        return stock.warehouses();
    }

    @RequiresPermission(module = ErpModule.STOCK, action = Action.UPDATE)
    @PostMapping(ApiRoutes.WAREHOUSES)
    @ResponseStatus(HttpStatus.CREATED)
    public WarehouseDto createWarehouse(@RequestBody SaveWarehouseRequest request) {
        return stock.createWarehouse(request);
    }

    @RequiresPermission(module = ErpModule.STOCK, action = Action.UPDATE)
    @PutMapping(ApiRoutes.WAREHOUSES + "/{id}")
    public WarehouseDto updateWarehouse(@PathVariable UUID id, @RequestBody SaveWarehouseRequest request) {
        return stock.updateWarehouse(id, request);
    }

    @RequiresPermission(module = ErpModule.STOCK, action = Action.UPDATE)
    @PatchMapping(ApiRoutes.WAREHOUSES + "/{id}/active")
    public WarehouseDto setWarehouseActive(@PathVariable UUID id, @RequestBody SetActiveRequest request) {
        return stock.setWarehouseActive(id, request != null && request.active());
    }

    @RequiresPermission(module = ErpModule.STOCK, action = Action.VIEW)
    @GetMapping(ApiRoutes.STOCK_POLICY)
    public com.csme.shared.dto.StockDtos.StockPolicy policy() {
        return new com.csme.shared.dto.StockDtos.StockPolicy(stock.negativeStockAllowed());
    }

    @RequiresPermission(module = ErpModule.SETTINGS, action = Action.UPDATE)
    @org.springframework.web.bind.annotation.PutMapping(ApiRoutes.STOCK_POLICY)
    public com.csme.shared.dto.StockDtos.StockPolicy setPolicy(@RequestBody com.csme.shared.dto.StockDtos.StockPolicy request) {
        return new com.csme.shared.dto.StockDtos.StockPolicy(stock.setNegativeStockAllowed(request != null && request.allowNegativeStock()));
    }

    @RequiresPermission(module = ErpModule.STOCK, action = Action.VIEW)
    @GetMapping(ApiRoutes.STOCK_LEVELS)
    public List<StockLevelDto> levels(@RequestParam(required = false) UUID warehouseId) {
        return stock.levels(warehouseId);
    }

    @RequiresPermission(module = ErpModule.STOCK, action = Action.VIEW)
    @GetMapping(ApiRoutes.STOCK_OVERVIEW)
    public StockOverview overview() {
        return stock.overview();
    }

    @RequiresPermission(module = ErpModule.STOCK, action = Action.VIEW)
    @GetMapping(ApiRoutes.STOCK_MOVEMENTS)
    public PageResponse<MovementDto> movements(@RequestParam(required = false) UUID productId,
                                               @RequestParam(required = false) UUID warehouseId,
                                               @RequestParam(required = false) String kind,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "50") int size) {
        return stock.movements(productId, warehouseId, kind, page, size);
    }

    @RequiresPermission(module = ErpModule.STOCK, action = Action.CREATE)
    @PostMapping(ApiRoutes.STOCK_OPERATIONS)
    @ResponseStatus(HttpStatus.CREATED)
    public MovementDto operation(@RequestBody StockOperationRequest request) {
        return stock.operation(request);
    }

    @RequiresPermission(module = ErpModule.STOCK, action = Action.CREATE)
    @PostMapping(ApiRoutes.STOCK_TRANSFERS)
    @ResponseStatus(HttpStatus.CREATED)
    public List<MovementDto> transfer(@RequestBody TransferRequest request) {
        return stock.transfer(request);
    }

    @RequiresPermission(module = ErpModule.STOCK, action = Action.VALIDATE)
    @PostMapping(ApiRoutes.STOCK_INVENTORIES)
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryResult inventory(@RequestBody InventoryRequest request) {
        return stock.inventory(request);
    }
}
