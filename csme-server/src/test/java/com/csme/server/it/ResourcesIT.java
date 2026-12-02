package com.csme.server.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.csme.shared.api.ApiError;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.dto.HrDtos.EmployeeDto;
import com.csme.shared.dto.HrDtos.LeaveDecision;
import com.csme.shared.dto.HrDtos.LeaveDto;
import com.csme.shared.dto.HrDtos.LeaveRequest;
import com.csme.shared.dto.HrDtos.PayrollRunDto;
import com.csme.shared.dto.HrDtos.PayrollSettingsDto;
import com.csme.shared.dto.HrDtos.PayslipAdjustment;
import com.csme.shared.dto.HrDtos.SaveEmployeeRequest;
import com.csme.shared.dto.OperationsDtos.AssetDto;
import com.csme.shared.dto.OperationsDtos.BusinessSummary;
import com.csme.shared.dto.OperationsDtos.OpportunityDto;
import com.csme.shared.dto.OperationsDtos.SalesReport;
import com.csme.shared.dto.OperationsDtos.SaveAssetRequest;
import com.csme.shared.dto.OperationsDtos.SaveOpportunityRequest;
import com.csme.shared.dto.OperationsDtos.SaveTaskRequest;
import com.csme.shared.dto.OperationsDtos.StageRequest;
import com.csme.shared.dto.OperationsDtos.TaskDto;
import com.csme.shared.dto.OperationsDtos.TaskStatusRequest;
import com.csme.shared.dto.PartnerDtos.CustomerDto;
import com.fasterxml.jackson.core.type.TypeReference;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RH (congés, paie), patrimoine, CRM, tâches, rapports. */
class ResourcesIT extends IntegrationTestBase {

    @Test
    void payrollUsesConfiguredRatesAndLeavesFollowTheBalance() throws Exception {
        Tenant t = newTenant("RH");
        String token = t.token();
        call(PUT(ApiRoutes.PAYROLL_SETTINGS), token, new PayrollSettingsDto(new BigDecimal("4.2"), new BigDecimal("11.2"),
                new BigDecimal("10"), new BigDecimal("18")), 200, PayrollSettingsDto.class);
        EmployeeDto e = call(POST(ApiRoutes.EMPLOYEES), token, new SaveEmployeeRequest(null, "Aline", "Mbarga", "Comptable", null,
                null, null, "aline@acme.cm", null, null, LocalDate.now().minusYears(1), "CDI", null, new BigDecimal("300000"),
                new BigDecimal("50000")), 201, EmployeeDto.class);
        assertThat(e.matricule()).isEqualTo("EMP-0001");
        ApiError cdd = call(POST(ApiRoutes.EMPLOYEES), token, new SaveEmployeeRequest(null, "Paul", "Ndjock", null, null, null, null,
                null, null, null, LocalDate.now(), "CDD", null, null, null), 400, ApiError.class);
        assertThat(cdd.fieldErrors()).containsKey("contractEnd");

        // Paie : brut 350 000 + prime 20 000 = 370 000 ; cotisation 4,2 % = 15 540 ; impôt 10 % de 354 460 = 35 446 ;
        // retenue 10 000 → net 309 014.
        PayrollRunDto run = call(POST(ApiRoutes.PAYROLL), token, new com.csme.server.api.HrController.GeneratePayrollRequest(
                LocalDate.now().minusMonths(1)), 201, PayrollRunDto.class);
        perform(POST(ApiRoutes.PAYROLL), token, new com.csme.server.api.HrController.GeneratePayrollRequest(
                LocalDate.now().minusMonths(1)), 409);
        run = call(PUT(ApiRoutes.PAYROLL + "/" + run.id() + "/payslips/" + run.payslips().getFirst().id()), token,
                new PayslipAdjustment(new BigDecimal("20000"), new BigDecimal("10000")), 200, PayrollRunDto.class);
        assertThat(run.payslips().getFirst().gross()).isEqualByComparingTo("370000");
        assertThat(run.payslips().getFirst().net()).isEqualByComparingTo("309014");
        run = call(POST(ApiRoutes.PAYROLL + "/" + run.id() + "/validate"), token, null, 200, PayrollRunDto.class);
        assertThat(run.status()).isEqualTo("VALIDATED");
        perform(PUT(ApiRoutes.PAYROLL + "/" + run.id() + "/payslips/" + run.payslips().getFirst().id()), token,
                new PayslipAdjustment(BigDecimal.ONE, null), 422);

        // Congés : 1,5 jour acquis par la paie ; une semaine de congés annuels dépasse le solde.
        LocalDate monday = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        ApiError balance = call(POST(ApiRoutes.LEAVES), token, new LeaveRequest(e.id(), "ANNUAL", monday, monday.plusDays(4), null),
                422, ApiError.class);
        assertThat(balance.code()).isEqualTo("LEAVE_BALANCE");
        LeaveDto sick = call(POST(ApiRoutes.LEAVES), token, new LeaveRequest(e.id(), "SICK", monday, monday.plusDays(6), "Grippe"),
                201, LeaveDto.class);
        assertThat(sick.days()).isEqualByComparingTo("5"); // jours ouvrés seulement
        perform(POST(ApiRoutes.LEAVES), token, new LeaveRequest(e.id(), "SICK", monday.plusDays(2), monday.plusDays(3), null), 422);
        perform(POST(ApiRoutes.LEAVES + "/" + sick.id() + "/decision"), token, new LeaveDecision(false, null), 400);
        LeaveDto approved = call(POST(ApiRoutes.LEAVES + "/" + sick.id() + "/decision"), token, new LeaveDecision(true, null), 200, LeaveDto.class);
        assertThat(approved.status()).isEqualTo("APPROVED");
        List<EmployeeDto> staff = call(GET(ApiRoutes.EMPLOYEES), token, null, 200, new TypeReference<>() { });
        assertThat(staff.getFirst().leaveBalance()).isEqualByComparingTo("1.5");

        // Isolation.
        Tenant other = newTenant("RHX");
        List<EmployeeDto> seen = call(GET(ApiRoutes.EMPLOYEES), other.token(), null, 200, new TypeReference<>() { });
        assertThat(seen).isEmpty();
    }

    @Test
    void assetsCrmTasksAndReports() throws Exception {
        Tenant t = newTenant("OPS");
        String token = t.token();
        AssetDto car = call(POST(ApiRoutes.ASSETS), token, new SaveAssetRequest(null, "Toyota Hilux", "VEHICLE",
                LocalDate.now().minusMonths(24), new BigDecimal("24000000"), 4, null, null, "LT-123-AB", null), 201, AssetDto.class);
        assertThat(car.code()).isEqualTo("IMMO-0001");
        assertThat(car.netBookValue()).isEqualByComparingTo("12000000"); // 2 ans sur 4

        OpportunityDto deal = call(POST(ApiRoutes.OPPORTUNITIES), token, new SaveOpportunityRequest("Équipement du nouvel hôtel", null,
                "Hôtel des Palmiers", "M. Ewane", null, null, new BigDecimal("8500000"), null, null, "Salon", null, null), 201,
                OpportunityDto.class);
        perform(PATCH(ApiRoutes.OPPORTUNITIES + "/" + deal.id() + "/stage"), token, new StageRequest("LOST", null), 400);
        OpportunityDto won = call(PATCH(ApiRoutes.OPPORTUNITIES + "/" + deal.id() + "/stage"), token, new StageRequest("WON", null),
                200, OpportunityDto.class);
        assertThat(won.customerId()).isNotNull();
        List<CustomerDto> customers = call(GET(ApiRoutes.CUSTOMERS), token, null, 200, new TypeReference<>() { });
        assertThat(customers).extracting(CustomerDto::name).containsExactly("Hôtel des Palmiers");

        TaskDto task = call(POST(ApiRoutes.TASKS), token, new SaveTaskRequest("Relancer les impayés", null, "HIGH", null,
                LocalDate.now().plusDays(2)), 201, TaskDto.class);
        TaskDto done = call(PATCH(ApiRoutes.TASKS + "/" + task.id() + "/status"), token, new TaskStatusRequest("DONE"), 200, TaskDto.class);
        assertThat(done.doneAt()).isNotNull();

        SalesReport report = call(GET(ApiRoutes.REPORTS_SALES), token, null, 200, SalesReport.class);
        assertThat(report.revenue()).isEqualByComparingTo("0");
        BusinessSummary summary = call(GET(ApiRoutes.BUSINESS_SUMMARY), token, null, 200, BusinessSummary.class);
        assertThat(summary.revenueByDay()).hasSize(14);
        assertThat(summary.openTasks()).isZero();
    }
}
