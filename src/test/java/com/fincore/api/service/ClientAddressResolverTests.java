
package com.fincore.api.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientAddressResolverTests {

    private final ClientAddressResolver resolver =
            new ClientAddressResolver();

    @Test
    void returnsRemoteAddress() {

        MockHttpServletRequest request =
                new MockHttpServletRequest();

        request.setRemoteAddr("192.0.2.10");

        assertEquals(
                "192.0.2.10",
                resolver.resolve(request)
        );
    }

    @Test
    void ignoresSpoofedForwardedHeaders() {

        MockHttpServletRequest request =
                new MockHttpServletRequest();

        request.setRemoteAddr("192.0.2.10");

        request.addHeader(
                "X-Forwarded-For",
                "203.0.113.99"
        );

        request.addHeader(
                "Forwarded",
                "for=203.0.113.99"
        );

        assertEquals(
                "192.0.2.10",
                resolver.resolve(request)
        );
    }

    @Test
    void differentConnectionsResolveIndependently() {

        MockHttpServletRequest first =
                new MockHttpServletRequest();

        MockHttpServletRequest second =
                new MockHttpServletRequest();

        first.setRemoteAddr("192.0.2.10");
        second.setRemoteAddr("192.0.2.20");

        assertEquals(
                "192.0.2.10",
                resolver.resolve(first)
        );

        assertEquals(
                "192.0.2.20",
                resolver.resolve(second)
        );
    }
}
