package com.csme.server.api;

import com.csme.server.application.OperationsService;
import com.csme.server.application.ReportService;
import com.csme.server.infrastructure.security.RequiresPermission;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.dto.OperationsDtos.AssetDto;
import com.csme.shared.dto.OperationsDtos.AssetEventDto;
import com.csme.shared.dto.OperationsDtos.AssetEventRequest;
import com.csme.shared.dto.OperationsDtos.AssetStatusRequest;
import com.csme.shared.dto.OperationsDtos.BusinessSummary;
import com.csme.shared.dto.OperationsDtos.CampaignDto;
import com.csme.shared.dto.OperationsDtos.OpportunityDto;
import com.csme.shared.dto.OperationsDtos.SalesReport;
import com.csme.shared.dto.OperationsDtos.SaveAssetRequest;
import com.csme.shared.dto.OperationsDtos.SaveCampaignRequest;
import com.csme.shared.dto.OperationsDtos.SaveOpportunityRequest;
import com.csme.shared.dto.OperationsDtos.SaveTaskRequest;
import com.csme.shared.dto.OperationsDtos.StageRequest;
import com.csme.shared.dto.OperationsDtos.TaskDto;
import com.csme.shared.dto.OperationsDtos.TaskStatusRequest;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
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
public class OperationsController {

    private final OperationsService ops;
    private final ReportService reports;

    public OperationsController(OperationsService ops, ReportService reports) {
        this.ops = ops;
        this.reports = reports;
    }

    // Patrimoine ----------------------------------------------------------------------
    @RequiresPermission(module = ErpModule.ASSETS, action = Action.VIEW)
    @GetMapping(ApiRoutes.ASSETS)
    public List<AssetDto> assets() {
        return ops.assets();
    }

    @RequiresPermission(module = ErpModule.ASSETS, action = Action.CREATE)
    @PostMapping(ApiRoutes.ASSETS)
    @ResponseStatus(HttpStatus.CREATED)
    public AssetDto createAsset(@RequestBody SaveAssetRequest request) {
        return ops.saveAsset(null, request);
    }

    @RequiresPermission(module = ErpModule.ASSETS, action = Action.UPDATE)
    @PutMapping(ApiRoutes.ASSETS + "/{id}")
    public AssetDto updateAsset(@PathVariable UUID id, @RequestBody SaveAssetRequest request) {
        return ops.saveAsset(id, request);
    }

    @RequiresPermission(module = ErpModule.ASSETS, action = Action.UPDATE)
    @PatchMapping(ApiRoutes.ASSETS + "/{id}/status")
    public AssetDto assetStatus(@PathVariable UUID id, @RequestBody AssetStatusRequest request) {
        return ops.setAssetStatus(id, request);
    }

    @RequiresPermission(module = ErpModule.ASSETS, action = Action.VIEW)
    @GetMapping(ApiRoutes.ASSETS + "/{id}/events")
    public List<AssetEventDto> assetEvents(@PathVariable UUID id) {
        return ops.assetEvents(id);
    }

    @RequiresPermission(module = ErpModule.ASSETS, action = Action.UPDATE)
    @PostMapping(ApiRoutes.ASSETS + "/{id}/events")
    @ResponseStatus(HttpStatus.CREATED)
    public List<AssetEventDto> addAssetEvent(@PathVariable UUID id, @RequestBody AssetEventRequest request) {
        return ops.addAssetEvent(id, request);
    }

    // CRM -----------------------------------------------------------------------------
    @RequiresPermission(module = ErpModule.CUSTOMERS, action = Action.VIEW)
    @GetMapping(ApiRoutes.OPPORTUNITIES)
    public List<OpportunityDto> opportunities() {
        return ops.opportunities();
    }

    @RequiresPermission(module = ErpModule.CUSTOMERS, action = Action.CREATE)
    @PostMapping(ApiRoutes.OPPORTUNITIES)
    @ResponseStatus(HttpStatus.CREATED)
    public OpportunityDto createOpportunity(@RequestBody SaveOpportunityRequest request) {
        return ops.saveOpportunity(null, request);
    }

    @RequiresPermission(module = ErpModule.CUSTOMERS, action = Action.UPDATE)
    @PutMapping(ApiRoutes.OPPORTUNITIES + "/{id}")
    public OpportunityDto updateOpportunity(@PathVariable UUID id, @RequestBody SaveOpportunityRequest request) {
        return ops.saveOpportunity(id, request);
    }

    @RequiresPermission(module = ErpModule.CUSTOMERS, action = Action.UPDATE)
    @PatchMapping(ApiRoutes.OPPORTUNITIES + "/{id}/stage")
    public OpportunityDto moveOpportunity(@PathVariable UUID id, @RequestBody StageRequest request) {
        return ops.moveOpportunity(id, request);
    }

    // Marketing -------------------------------------------------------------------------
    @RequiresPermission(module = ErpModule.MARKETING, action = Action.VIEW)
    @GetMapping(ApiRoutes.CAMPAIGNS)
    public List<CampaignDto> campaigns() {
        return ops.campaigns();
    }

    @RequiresPermission(module = ErpModule.MARKETING, action = Action.CREATE)
    @PostMapping(ApiRoutes.CAMPAIGNS)
    @ResponseStatus(HttpStatus.CREATED)
    public CampaignDto createCampaign(@RequestBody SaveCampaignRequest request) {
        return ops.saveCampaign(null, request);
    }

    @RequiresPermission(module = ErpModule.MARKETING, action = Action.UPDATE)
    @PutMapping(ApiRoutes.CAMPAIGNS + "/{id}")
    public CampaignDto updateCampaign(@PathVariable UUID id, @RequestBody SaveCampaignRequest request) {
        return ops.saveCampaign(id, request);
    }

    // Tâches ------------------------------------------------------------------------------
    @RequiresPermission(module = ErpModule.PRODUCTIVITY, action = Action.VIEW)
    @GetMapping(ApiRoutes.TASKS)
    public List<TaskDto> tasks() {
        return ops.tasks();
    }

    @RequiresPermission(module = ErpModule.PRODUCTIVITY, action = Action.CREATE)
    @PostMapping(ApiRoutes.TASKS)
    @ResponseStatus(HttpStatus.CREATED)
    public TaskDto createTask(@RequestBody SaveTaskRequest request) {
        return ops.saveTask(null, request);
    }

    @RequiresPermission(module = ErpModule.PRODUCTIVITY, action = Action.UPDATE)
    @PutMapping(ApiRoutes.TASKS + "/{id}")
    public TaskDto updateTask(@PathVariable UUID id, @RequestBody SaveTaskRequest request) {
        return ops.saveTask(id, request);
    }

    @RequiresPermission(module = ErpModule.PRODUCTIVITY, action = Action.UPDATE)
    @PatchMapping(ApiRoutes.TASKS + "/{id}/status")
    public TaskDto moveTask(@PathVariable UUID id, @RequestBody TaskStatusRequest request) {
        return ops.moveTask(id, request == null ? null : request.status());
    }

    @RequiresPermission(module = ErpModule.PRODUCTIVITY, action = Action.DELETE)
    @DeleteMapping(ApiRoutes.TASKS + "/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTask(@PathVariable UUID id) {
        ops.deleteTask(id);
    }

    // Rapports ----------------------------------------------------------------------------
    @RequiresPermission(module = ErpModule.REPORTS, action = Action.VIEW)
    @GetMapping(ApiRoutes.REPORTS_SALES)
    public SalesReport sales(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        return reports.sales(from, to);
    }

    @RequiresPermission(module = ErpModule.DASHBOARD, action = Action.VIEW)
    @GetMapping(ApiRoutes.BUSINESS_SUMMARY)
    public BusinessSummary summary() {
        return reports.summary();
    }
}
