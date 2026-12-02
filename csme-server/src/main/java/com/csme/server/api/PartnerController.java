package com.csme.server.api;

import com.csme.server.application.PartnerService;
import com.csme.server.infrastructure.security.RequiresPermission;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.dto.CompanyDtos.SetActiveRequest;
import com.csme.shared.dto.PartnerDtos.CustomerDto;
import com.csme.shared.dto.PartnerDtos.SaveCustomerRequest;
import com.csme.shared.dto.PartnerDtos.SaveSupplierRequest;
import com.csme.shared.dto.PartnerDtos.SupplierDto;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PartnerController {

    private final PartnerService partners;

    public PartnerController(PartnerService partners) {
        this.partners = partners;
    }

    @RequiresPermission(module = ErpModule.CUSTOMERS, action = Action.VIEW)
    @GetMapping(ApiRoutes.CUSTOMERS)
    public List<CustomerDto> customers() {
        return partners.customers();
    }

    @RequiresPermission(module = ErpModule.CUSTOMERS, action = Action.VIEW)
    @GetMapping(ApiRoutes.CUSTOMERS + "/{id}")
    public CustomerDto customer(@PathVariable UUID id) {
        return partners.customer(id);
    }

    @RequiresPermission(module = ErpModule.CUSTOMERS, action = Action.CREATE)
    @PostMapping(ApiRoutes.CUSTOMERS)
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerDto createCustomer(@RequestBody SaveCustomerRequest request) {
        return partners.createCustomer(request);
    }

    @RequiresPermission(module = ErpModule.CUSTOMERS, action = Action.UPDATE)
    @PutMapping(ApiRoutes.CUSTOMERS + "/{id}")
    public CustomerDto updateCustomer(@PathVariable UUID id, @RequestBody SaveCustomerRequest request) {
        return partners.updateCustomer(id, request);
    }

    @RequiresPermission(module = ErpModule.CUSTOMERS, action = Action.UPDATE)
    @PatchMapping(ApiRoutes.CUSTOMERS + "/{id}/active")
    public CustomerDto setCustomerActive(@PathVariable UUID id, @RequestBody SetActiveRequest request) {
        return partners.setCustomerActive(id, request != null && request.active());
    }

    @RequiresPermission(module = ErpModule.SUPPLIERS, action = Action.VIEW)
    @GetMapping(ApiRoutes.SUPPLIERS)
    public List<SupplierDto> suppliers() {
        return partners.suppliers();
    }

    @RequiresPermission(module = ErpModule.SUPPLIERS, action = Action.CREATE)
    @PostMapping(ApiRoutes.SUPPLIERS)
    @ResponseStatus(HttpStatus.CREATED)
    public SupplierDto createSupplier(@RequestBody SaveSupplierRequest request) {
        return partners.createSupplier(request);
    }

    @RequiresPermission(module = ErpModule.SUPPLIERS, action = Action.UPDATE)
    @PutMapping(ApiRoutes.SUPPLIERS + "/{id}")
    public SupplierDto updateSupplier(@PathVariable UUID id, @RequestBody SaveSupplierRequest request) {
        return partners.updateSupplier(id, request);
    }

    @RequiresPermission(module = ErpModule.SUPPLIERS, action = Action.UPDATE)
    @PatchMapping(ApiRoutes.SUPPLIERS + "/{id}/active")
    public SupplierDto setSupplierActive(@PathVariable UUID id, @RequestBody SetActiveRequest request) {
        return partners.setSupplierActive(id, request != null && request.active());
    }
}
