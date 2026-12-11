package com.wheelshiftpro.security;

import com.wheelshiftpro.service.RequestClientInfo;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;

/** {@link RequestClientInfo} from the request bound to the current thread. */
@Component
public class HttpRequestClientInfo implements RequestClientInfo {

    private static final int MAX_USER_AGENT = 1024;

    @Override
    public Optional<String> ipAddress() {
        return request().map(HttpServletRequest::getRemoteAddr);
    }

    @Override
    public Optional<String> userAgent() {
        return request().map(r -> r.getHeader("User-Agent"))
                .map(ua -> ua.length() > MAX_USER_AGENT ? ua.substring(0, MAX_USER_AGENT) : ua);
    }

    private static Optional<HttpServletRequest> request() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? Optional.of(attributes.getRequest())
                : Optional.empty();
    }
}
