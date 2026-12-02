package com.csme.server.api;

import com.csme.server.application.SetupService;
import com.csme.server.infrastructure.security.PublicEndpoint;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.dto.AuthDtos.TokenResponse;
import com.csme.shared.dto.SetupDtos.SetupRequest;
import com.csme.shared.dto.SetupDtos.SetupStatus;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SetupController {

    private final SetupService setup;

    public SetupController(SetupService setup) {
        this.setup = setup;
    }

    @PublicEndpoint
    @GetMapping(ApiRoutes.SETUP_STATUS)
    public SetupStatus status() {
        return setup.status();
    }

    @PublicEndpoint
    @PostMapping(ApiRoutes.SETUP)
    @ResponseStatus(HttpStatus.CREATED)
    public TokenResponse setup(@RequestBody SetupRequest request) {
        return setup.setup(request);
    }
}
