package com.csme.server.api;

import com.csme.server.application.HrService;
import com.csme.server.infrastructure.security.RequiresPermission;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.dto.HrDtos.EmployeeDto;
import com.csme.shared.dto.HrDtos.EmployeeStatusRequest;
import com.csme.shared.dto.HrDtos.HrOverview;
import com.csme.shared.dto.HrDtos.LeaveDecision;
import com.csme.shared.dto.HrDtos.LeaveDto;
import com.csme.shared.dto.HrDtos.LeaveRequest;
import com.csme.shared.dto.HrDtos.PayrollRunDto;
import com.csme.shared.dto.HrDtos.PayrollSettingsDto;
import com.csme.shared.dto.HrDtos.PayslipAdjustment;
import com.csme.shared.dto.HrDtos.SaveEmployeeRequest;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.time.LocalDate;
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
public class HrController {

    public record GeneratePayrollRequest(LocalDate period) {
    }

    private final HrService hr;

    public HrController(HrService hr) {
        this.hr = hr;
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.VIEW)
    @GetMapping(ApiRoutes.HR_OVERVIEW)
    public HrOverview overview() {
        return hr.overview();
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.VIEW)
    @GetMapping(ApiRoutes.EMPLOYEES)
    public List<EmployeeDto> employees() {
        return hr.employees();
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.CREATE)
    @PostMapping(ApiRoutes.EMPLOYEES)
    @ResponseStatus(HttpStatus.CREATED)
    public EmployeeDto create(@RequestBody SaveEmployeeRequest request) {
        return hr.createEmployee(request);
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.UPDATE)
    @PutMapping(ApiRoutes.EMPLOYEES + "/{id}")
    public EmployeeDto update(@PathVariable UUID id, @RequestBody SaveEmployeeRequest request) {
        return hr.updateEmployee(id, request);
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.UPDATE)
    @PatchMapping(ApiRoutes.EMPLOYEES + "/{id}/status")
    public EmployeeDto status(@PathVariable UUID id, @RequestBody EmployeeStatusRequest request) {
        return hr.setStatus(id, request);
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.VIEW)
    @GetMapping(ApiRoutes.LEAVES)
    public List<LeaveDto> leaves() {
        return hr.leaves();
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.CREATE)
    @PostMapping(ApiRoutes.LEAVES)
    @ResponseStatus(HttpStatus.CREATED)
    public LeaveDto requestLeave(@RequestBody LeaveRequest request) {
        return hr.requestLeave(request);
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.VALIDATE)
    @PostMapping(ApiRoutes.LEAVES + "/{id}/decision")
    public LeaveDto decide(@PathVariable UUID id, @RequestBody LeaveDecision request) {
        return hr.decideLeave(id, request);
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.VIEW)
    @GetMapping(ApiRoutes.PAYROLL_SETTINGS)
    public PayrollSettingsDto settings() {
        return hr.settings();
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.UPDATE)
    @PutMapping(ApiRoutes.PAYROLL_SETTINGS)
    public PayrollSettingsDto saveSettings(@RequestBody PayrollSettingsDto request) {
        return hr.saveSettings(request);
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.VIEW)
    @GetMapping(ApiRoutes.PAYROLL)
    public List<PayrollRunDto> runs() {
        return hr.runs();
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.VIEW)
    @GetMapping(ApiRoutes.PAYROLL + "/{id}")
    public PayrollRunDto run(@PathVariable UUID id) {
        return hr.run(id, true);
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.CREATE)
    @PostMapping(ApiRoutes.PAYROLL)
    @ResponseStatus(HttpStatus.CREATED)
    public PayrollRunDto generate(@RequestBody GeneratePayrollRequest request) {
        return hr.generate(request == null ? null : request.period());
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.UPDATE)
    @PutMapping(ApiRoutes.PAYROLL + "/{id}/payslips/{payslipId}")
    public PayrollRunDto adjust(@PathVariable UUID id, @PathVariable UUID payslipId, @RequestBody PayslipAdjustment request) {
        return hr.adjust(id, payslipId, request);
    }

    @RequiresPermission(module = ErpModule.HR, action = Action.VALIDATE)
    @PostMapping(ApiRoutes.PAYROLL + "/{id}/validate")
    public PayrollRunDto validate(@PathVariable UUID id) {
        return hr.validateRun(id);
    }
}
