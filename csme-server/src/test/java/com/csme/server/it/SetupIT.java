package com.csme.server.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.csme.shared.api.ApiError;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.dto.SetupDtos.SetupRequest;
import com.csme.shared.dto.SetupDtos.SetupStatus;
import org.junit.jupiter.api.Test;

/**
 * Sur un serveur partagé, la configuration par l'interface est désactivée : personne ne peut « s'approprier »
 * le serveur. Le parcours complet du premier lancement est vérifié en mode local (LocalServerCheck, CI).
 */
class SetupIT extends IntegrationTestBase {

    @Test
    void setupIsDisabledOnASharedServer() throws Exception {
        SetupStatus status = call(GET(ApiRoutes.SETUP_STATUS), null, null, 200, SetupStatus.class);
        assertThat(status.needsSetup()).isFalse();

        ApiError refused = call(POST(ApiRoutes.SETUP), null, new SetupRequest("Pirate", null, "XAF", "CM",
                "Pirate", "pirate@example.test", "Pirate-Passw0rd"), 422, ApiError.class);
        assertThat(refused.code()).isEqualTo("SETUP_DISABLED");
    }
}
