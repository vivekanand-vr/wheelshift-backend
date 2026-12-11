package com.wheelshiftpro.service;

import java.util.Optional;

/**
 * The client of the current HTTP request, for services that record it (e.g. the file access log) without
 * depending on servlet types. Empty outside a request (schedulers, async work).
 */
public interface RequestClientInfo {

    /** The client IP ({@code getRemoteAddr()}; trusted proxies are resolved by server.forward-headers-strategy). */
    Optional<String> ipAddress();

    Optional<String> userAgent();
}
