package com.csme.shared.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Clients et fournisseurs. */
public final class PartnerDtos {

    private PartnerDtos() {
    }

    /** {@code kind} : INDIVIDUAL (particulier) ou COMPANY (entreprise). {@code balance} : reste dû par le client. */
    public record CustomerDto(UUID id, String code, String name, String kind, String phone, String email, String address,
                              String city, String taxId, BigDecimal creditLimit, String notes, boolean active,
                              BigDecimal balance, BigDecimal revenue, Instant createdAt) {
    }

    /** Code facultatif : attribué automatiquement (CLI-0001…) s'il est laissé vide. */
    public record SaveCustomerRequest(String code, String name, String kind, String phone, String email, String address,
                                      String city, String taxId, BigDecimal creditLimit, String notes) {
    }

    /** {@code balance} : reste dû au fournisseur. */
    public record SupplierDto(UUID id, String code, String name, String contact, String phone, String email, String address,
                              String city, String taxId, String notes, boolean active, BigDecimal balance,
                              BigDecimal purchases, Instant createdAt) {
    }

    public record SaveSupplierRequest(String code, String name, String contact, String phone, String email, String address,
                                      String city, String taxId, String notes) {
    }

    /** Référence courte vers un client ou un fournisseur. */
    public record PartnerRef(UUID id, String code, String name) {
    }
}
