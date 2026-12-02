package com.csme.shared.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Caisses, sessions, opérations ; comptes bancaires et rapprochement. */
public final class CashDtos {

    private CashDtos() {
    }

    public record CashRegisterDto(UUID id, String name, UUID agencyId, String agencyName, boolean active,
                                  UUID openSessionId, String openedBy, Instant openedAt, BigDecimal currentCash) {
    }

    public record SaveCashRegisterRequest(String name, UUID agencyId) {
    }

    public record OpenSessionRequest(BigDecimal openingFloat) {
    }

    public record CloseSessionRequest(BigDecimal countedCash, String note) {
    }

    /** Totaux d'une session par moyen de paiement. */
    public record MethodTotal(String method, String kind, BigDecimal amount) {
    }

    public record CashSessionDto(UUID id, UUID registerId, String registerName, String status, Instant openedAt,
                                 String openedBy, BigDecimal openingFloat, Instant closedAt, String closedBy,
                                 BigDecimal expectedCash, BigDecimal countedCash, BigDecimal difference, String closingNote,
                                 BigDecimal receipts, BigDecimal disbursements, List<MethodTotal> byMethod) {
    }

    public record CashOperationDto(UUID id, String kind, BigDecimal amount, String method, String methodKind, String label,
                                   String reference, String userEmail, Instant occurredAt) {
    }

    /**
     * Opération manuelle : RECEIPT (encaissement divers), DISBURSEMENT (décaissement), WITHDRAWAL (retrait vers la
     * banque ou le coffre), DEPOSIT (apport). Montant toujours positif ; le sens dépend du type.
     */
    public record CashOperationRequest(String kind, BigDecimal amount, UUID methodId, String label, String reference) {
    }

    public record BankAccountDto(UUID id, String name, String bank, String accountNumber, BigDecimal openingBalance,
                                 BigDecimal balance, BigDecimal reconciledBalance, long unreconciled, boolean active) {
    }

    public record SaveBankAccountRequest(String name, String bank, String accountNumber, BigDecimal openingBalance) {
    }

    public record BankTransactionDto(UUID id, LocalDate occurredOn, String label, BigDecimal amount, String reference,
                                     boolean reconciled) {
    }

    public record BankTransactionRequest(LocalDate occurredOn, String label, BigDecimal amount, String reference) {
    }

    public record ReconcileRequest(List<UUID> transactionIds) {
    }
}
