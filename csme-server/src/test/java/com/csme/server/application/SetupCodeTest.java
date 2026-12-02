package com.csme.server.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SetupCodeTest {

    @Test
    void derivesAReadableCodeFromTheCompanyName() {
        assertThat(SetupService.companyCode("Établissements Ngoa & Fils")).isEqualTo("ETABLISSEMEN");
        assertThat(SetupService.companyCode("Acme")).isEqualTo("ACME");
        assertThat(SetupService.companyCode("  ")).isEqualTo("ENTREPRISE");
        assertThat(SetupService.companyCode("&")).isEqualTo("ENTREPRISE");
        assertThat(SetupService.companyCode(null)).isEqualTo("ENTREPRISE");
    }
}
