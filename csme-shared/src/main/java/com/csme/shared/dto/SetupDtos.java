package com.csme.shared.dto;

/** Premier lancement d'une installation locale. */
public final class SetupDtos {

    private SetupDtos() {
    }

    /** {@code needsSetup} : aucune entreprise ni aucun compte n'existe encore. */
    public record SetupStatus(boolean needsSetup) {
    }

    /** L'entreprise et le compte de son directeur général, créés en une seule étape. */
    public record SetupRequest(
            String companyName,
            String legalName,
            String currency,
            String country,
            String adminFullName,
            String adminEmail,
            String adminPassword) {
        @Override
        public String toString() {
            return "SetupRequest[companyName=" + companyName + ", adminEmail=" + adminEmail + "]";
        }
    }
}
