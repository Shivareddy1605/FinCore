package com.fincore.api.service;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public final class DeploymentMode {
    private final boolean sandbox;

    public DeploymentMode(Environment env) {
        if (env.matchesProfiles("prod", "production")) {
            throw new IllegalStateException("Production is locked pending lender, security and provider approval");
        }
        sandbox = env.matchesProfiles("dev", "test", "demo");
        if (sandbox && env.getProperty("RENDER", Boolean.class, false)) {
            throw new IllegalStateException("Local sandbox profiles cannot run on the hosted pilot");
        }
    }

    public boolean sandbox() { return sandbox; }
}
