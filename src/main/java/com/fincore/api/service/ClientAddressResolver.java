
package com.fincore.api.service;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

@Component
public class ClientAddressResolver {

    public String resolve(HttpServletRequest request) {
        return request.getRemoteAddr();
    }
}
