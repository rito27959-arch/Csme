package com.csme.shared.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Entrepôts, niveaux de stock, mouvements, transferts et inventaires. */
public final class StockDtos {

    private StockDtos() {
    }

    public record WarehouseDto(UUID id, String code, String name, UUID agencyId, String agencyName, boolean active,
                               long products, BigDecimal value) {
    }

    public record SaveWarehouseRequest(String code, String name, UUID agencyId) {
    }

    public record StockLevelDto(UUID productId, String sku, String productName, String unit, UUID warehouseId,
                                String warehouseName, BigDecimal quantity, BigDecimal minStock, BigDecimal unitCost,
                                BigDecimal value) {
    }

    /**
     * Mouvement de stock (historique immuable). {@code kind} : ENTRY, EXIT, TRANSFER_IN, TRANSFER_OUT, ADJUSTMENT,
     * DAMAGED, EXPIRED, SALE, SALE_RETURN, PURCHASE, PURCHASE_RETURN. {@code quantity} est signée.
     */
    public record MovementDto(long id, Instant occurredAt, String kind, UUID productId, String sku, String productName,
                              String warehouseName, BigDecimal quantity, BigDecimal balance, BigDecimal unitCost,
                              String reference, String reason, String userEmail) {
    }

    /** Opération manuelle : ENTRY, EXIT, DAMAGED ou EXPIRED. La quantité est toujours positive. */
    public record StockOperationRequest(String kind, UUID productId, UUID warehouseId, BigDecimal quantity,
                                        BigDecimal unitCost, String reference, String reason) {
    }

    public record TransferRequest(UUID productId, UUID fromWarehouseId, UUID toWarehouseId, BigDecimal quantity,
                                  String reason) {
    }

    public record InventoryLine(UUID productId, BigDecimal countedQuantity) {
    }

    /** Inventaire : chaque quantité comptée remplace la quantité théorique ; l'écart devient un ajustement. */
    public record InventoryRequest(UUID warehouseId, List<InventoryLine> lines, String reason) {
    }

    public record InventoryResult(String reference, int adjustedLines, BigDecimal valueDifference) {
    }

    public record StockOverview(BigDecimal totalValue, long trackedProducts, long lowStock, long outOfStock,
                                long movementsToday) {
    }

    /** Politique de l'entreprise : autoriser ou non les sorties qui rendent le stock négatif. */
    public record StockPolicy(boolean allowNegativeStock) {
    }
}
