package com.csme.shared.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Ressources humaines : employés, contrats, congés, paie. */
public final class HrDtos {

    private HrDtos() {
    }

    /** {@code contractType} : CDI, CDD, STAGE, CONSULTANT, JOURNALIER ; {@code status} : ACTIVE, SUSPENDED, LEFT. */
    public record EmployeeDto(UUID id, String matricule, String firstName, String lastName, String jobTitle, UUID departmentId,
                              String departmentName, UUID agencyId, String agencyName, String phone, String email,
                              String address, LocalDate birthDate, LocalDate hireDate, String contractType,
                              LocalDate contractEnd, BigDecimal baseSalary, BigDecimal allowances, BigDecimal leaveBalance,
                              String status, LocalDate exitDate) {

        public String fullName() {
            return firstName + " " + lastName;
        }
    }

    public record SaveEmployeeRequest(String matricule, String firstName, String lastName, String jobTitle, UUID departmentId,
                                      UUID agencyId, String phone, String email, String address, LocalDate birthDate,
                                      LocalDate hireDate, String contractType, LocalDate contractEnd, BigDecimal baseSalary,
                                      BigDecimal allowances) {
    }

    public record EmployeeStatusRequest(String status, LocalDate exitDate) {
    }

    /** {@code kind} : ANNUAL, SICK, MATERNITY, PATERNITY, UNPAID, OTHER ; {@code status} : PENDING, APPROVED, REJECTED, CANCELLED. */
    public record LeaveDto(UUID id, UUID employeeId, String employeeName, String kind, LocalDate startDate, LocalDate endDate,
                           BigDecimal days, String reason, String status, String decidedBy, Instant decidedAt,
                           String decisionNote, Instant createdAt) {
    }

    public record LeaveRequest(UUID employeeId, String kind, LocalDate startDate, LocalDate endDate, String reason) {
    }

    public record LeaveDecision(boolean approved, String note) {
    }

    public record PayrollSettingsDto(BigDecimal employeeSocialRate, BigDecimal employerSocialRate, BigDecimal incomeTaxRate,
                                     BigDecimal annualLeaveDays) {
    }

    public record PayslipDto(UUID id, UUID employeeId, String matricule, String employeeName, String jobTitle,
                             BigDecimal baseSalary, BigDecimal allowances, BigDecimal bonus, BigDecimal deductions,
                             BigDecimal gross, BigDecimal employeeSocial, BigDecimal incomeTax, BigDecimal net,
                             BigDecimal employerSocial) {
    }

    public record PayrollRunDto(UUID id, LocalDate period, String status, BigDecimal grossTotal, BigDecimal netTotal,
                                BigDecimal employerTotal, int employees, Instant validatedAt, String validatedBy,
                                List<PayslipDto> payslips) {
    }

    /** Ajustement d'un bulletin en brouillon (prime, retenue). */
    public record PayslipAdjustment(BigDecimal bonus, BigDecimal deductions) {
    }

    public record HrOverview(long activeEmployees, long onLeaveToday, long pendingLeaves, long contractsEndingSoon,
                             BigDecimal monthlyPayroll) {
    }
}
