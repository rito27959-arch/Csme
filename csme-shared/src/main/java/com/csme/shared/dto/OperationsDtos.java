package com.csme.shared.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Patrimoine, CRM / marketing, tâches et rapports. */
public final class OperationsDtos {

    private OperationsDtos() {
    }

    // ------------------------------------------------------------------ patrimoine

    /** {@code category} : BUILDING, VEHICLE, EQUIPMENT, IT, FURNITURE, LAND, OTHER ; {@code status} : IN_SERVICE, MAINTENANCE, DISPOSED. */
    public record AssetDto(UUID id, String code, String name, String category, LocalDate acquiredOn, BigDecimal cost,
                           int usefulLifeYears, BigDecimal accumulatedDepreciation, BigDecimal netBookValue, UUID agencyId,
                           String agencyName, UUID employeeId, String employeeName, String serialNumber, String status,
                           LocalDate disposedOn, String notes, BigDecimal maintenanceCost) {
    }

    public record SaveAssetRequest(String code, String name, String category, LocalDate acquiredOn, BigDecimal cost,
                                   Integer usefulLifeYears, UUID agencyId, UUID employeeId, String serialNumber, String notes) {
    }

    public record AssetStatusRequest(String status, LocalDate date) {
    }

    public record AssetEventDto(UUID id, String kind, LocalDate occurredOn, BigDecimal cost, String note, String userEmail) {
    }

    public record AssetEventRequest(String kind, LocalDate occurredOn, BigDecimal cost, String note) {
    }

    // ------------------------------------------------------------------ CRM et marketing

    /** {@code stage} : NEW, QUALIFIED, PROPOSAL, NEGOTIATION, WON, LOST. */
    public record OpportunityDto(UUID id, String title, UUID customerId, String customerName, String prospectName, String contact,
                                 String phone, String email, BigDecimal amount, String stage, LocalDate expectedClose,
                                 UUID ownerId, String ownerName, String source, UUID campaignId, String campaignName,
                                 String notes, String lostReason, Instant createdAt, Instant updatedAt) {

        public String party() {
            return customerName != null ? customerName : prospectName;
        }
    }

    public record SaveOpportunityRequest(String title, UUID customerId, String prospectName, String contact, String phone,
                                         String email, BigDecimal amount, LocalDate expectedClose, UUID ownerId, String source,
                                         UUID campaignId, String notes) {
    }

    public record StageRequest(String stage, String lostReason) {
    }

    /** {@code channel} : SMS, EMAIL, SOCIAL, RADIO, TV, FLYER, EVENT, OTHER ; {@code status} : PLANNED, RUNNING, DONE, CANCELLED. */
    public record CampaignDto(UUID id, String name, String channel, String status, LocalDate startDate, LocalDate endDate,
                              BigDecimal budget, BigDecimal spent, String audience, int reach, String notes, long leads,
                              long won, BigDecimal wonAmount) {
    }

    public record SaveCampaignRequest(String name, String channel, String status, LocalDate startDate, LocalDate endDate,
                                      BigDecimal budget, BigDecimal spent, String audience, Integer reach, String notes) {
    }

    // ------------------------------------------------------------------ tâches

    /** {@code status} : TODO, IN_PROGRESS, DONE ; {@code priority} : LOW, NORMAL, HIGH, URGENT. */
    public record TaskDto(UUID id, String title, String description, String status, String priority, UUID assigneeId,
                          String assigneeName, LocalDate dueDate, String createdBy, Instant doneAt, Instant createdAt) {
    }

    public record SaveTaskRequest(String title, String description, String priority, UUID assigneeId, LocalDate dueDate) {
    }

    public record TaskStatusRequest(String status) {
    }

    // ------------------------------------------------------------------ rapports

    public record NamedAmount(String label, BigDecimal amount, BigDecimal quantity) {
    }

    public record SalesReport(LocalDate from, LocalDate to, BigDecimal revenue, BigDecimal grossMargin, long invoices,
                              BigDecimal averageBasket, List<NamedAmount> byMonth, List<NamedAmount> topProducts,
                              List<NamedAmount> topCustomers, List<NamedAmount> bySalesperson, List<NamedAmount> byCategory,
                              List<NamedAmount> byPaymentMethod) {
    }

    /** Tableau de bord métier de l'entreprise. */
    public record BusinessSummary(BigDecimal revenueThisMonth, BigDecimal revenueLastMonth, BigDecimal collectedToday,
                                  BigDecimal receivables, BigDecimal overdueReceivables, BigDecimal payables,
                                  BigDecimal stockValue, long lowStock, long outOfStock, BigDecimal expensesThisMonth,
                                  long openCashSessions, long pendingLeaves, long openTasks, List<NamedAmount> revenueByDay,
                                  List<NamedAmount> topProducts) {
    }
}
