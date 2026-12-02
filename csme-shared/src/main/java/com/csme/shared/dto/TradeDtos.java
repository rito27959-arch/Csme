package com.csme.shared.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Documents commerciaux : ventes (devis, commandes, factures, avoirs) et achats (demandes, bons de commande,
 * réceptions, factures fournisseurs, retours). Même structure des deux côtés.
 */
public final class TradeDtos {

    private TradeDtos() {
    }

    /** {@code side} : SALE ou PURCHASE. */
    public record DocumentSummary(UUID id, String side, String kind, String number, String status, UUID partnerId,
                                  String partnerName, LocalDate issueDate, LocalDate dueDate, BigDecimal total,
                                  BigDecimal paid, BigDecimal credited, BigDecimal due, String salesperson,
                                  String sourceNumber, Instant createdAt) {

        public boolean overdue() {
            return dueDate != null && due != null && due.signum() > 0 && dueDate.isBefore(LocalDate.now())
                    && ("VALIDATED".equals(status) || "PARTIAL".equals(status));
        }
    }

    public record LineDto(UUID id, int lineNo, UUID productId, String sku, String description, String unit,
                          BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountRate, BigDecimal taxRate,
                          BigDecimal netAmount, BigDecimal taxAmount, BigDecimal processedQuantity) {
    }

    public record PaymentDto(UUID id, BigDecimal amount, String method, String methodKind, String reference,
                             LocalDate paidOn, String note, String userEmail, Instant createdAt) {
    }

    /** Document lié (source ou suite) affiché dans la fiche. */
    public record LinkedDocument(UUID id, String kind, String number, String status, BigDecimal total) {
    }

    public record DocumentDto(UUID id, String side, String kind, String number, String status, UUID partnerId,
                              String partnerName, String partnerPhone, String partnerAddress, UUID warehouseId,
                              String warehouseName, UUID salespersonId, String salesperson, LocalDate issueDate,
                              LocalDate dueDate, BigDecimal discountRate, BigDecimal subtotal, BigDecimal discountTotal,
                              BigDecimal taxTotal, BigDecimal total, BigDecimal paid, BigDecimal credited, BigDecimal due,
                              String notes, String cancelReason, Boolean restock, String createdBy, Instant validatedAt,
                              String validatedBy, List<LineDto> lines, List<PaymentDto> payments,
                              List<LinkedDocument> linked, Instant createdAt) {
    }

    /** Ligne saisie : produit du catalogue ou libellé libre (prestation). */
    public record LineInput(UUID productId, String description, BigDecimal quantity, BigDecimal unitPrice,
                            BigDecimal discountRate, BigDecimal taxRate) {
    }

    public record SaveDocumentRequest(String kind, UUID partnerId, UUID warehouseId, UUID salespersonId,
                                      LocalDate issueDate, LocalDate dueDate, BigDecimal discountRate, String notes,
                                      List<LineInput> lines) {
    }

    /** Transformation : devis → commande ou facture ; commande → facture ; demande d'achat → bon de commande… */
    public record ConvertRequest(String targetKind) {
    }

    public record CancelRequest(String reason) {
    }

    /** Paiement total ou partiel ; {@code cashRegisterId} ou {@code bankAccountId} selon le moyen de paiement. */
    public record PaymentRequest(BigDecimal amount, UUID methodId, String reference, LocalDate paidOn,
                                 UUID cashRegisterId, UUID bankAccountId, String note) {
    }

    public record ReturnLine(UUID lineId, BigDecimal quantity) {
    }

    /**
     * Retour client (avoir) ou retour fournisseur. {@code restock} : remettre en stock (marchandise en bon état).
     * {@code refund} : rembourser immédiatement le trop-perçu avec {@code refundMethodId}.
     */
    public record ReturnRequest(List<ReturnLine> lines, String reason, boolean restock, UUID warehouseId,
                                boolean refund, UUID refundMethodId, UUID cashRegisterId, UUID bankAccountId) {
    }

    /** Réception d'une commande fournisseur : quantités reçues par ligne, entrepôt de destination. */
    public record ReceiveRequest(UUID warehouseId, List<ReturnLine> lines, String reference) {
    }

    public record PaymentMethodDto(UUID id, String name, String kind, boolean active) {
    }

    public record SavePaymentMethodRequest(String name, String kind) {
    }

    /** Synthèse d'une liste de documents (bandeau d'indicateurs). */
    public record TradeOverview(BigDecimal invoicedThisMonth, BigDecimal invoicedLastMonth, BigDecimal collectedThisMonth,
                                BigDecimal outstanding, BigDecimal overdue, long overdueCount, long openQuotes,
                                BigDecimal openQuotesAmount, long openOrders) {
    }

    public record SalesTargetDto(UUID id, UUID userId, String userName, LocalDate month, BigDecimal targetAmount,
                                 BigDecimal commissionRate, BigDecimal achieved, BigDecimal commission) {
    }

    public record SaveSalesTargetRequest(UUID userId, LocalDate month, BigDecimal targetAmount, BigDecimal commissionRate) {
    }

    public record SalespersonDto(UUID id, String fullName) {
    }
}
