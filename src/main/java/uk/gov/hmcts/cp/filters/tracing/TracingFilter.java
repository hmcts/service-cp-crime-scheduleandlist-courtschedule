package uk.gov.hmcts.cp.filters.tracing;

import jakarta.annotation.Nonnull;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
public class TracingFilter extends OncePerRequestFilter {

    public static final String CORRELATION_ID_KEY = "X-Correlation-Id";
    public static final String APPLICATION_NAME = "applicationName";

    private static final String ROOT_PATH = "/";

    private final String applicationName;
    private final String managementBasePath;
    private final UUIDService uuidService;

    public TracingFilter(@Value("${spring.application.name}") final String applicationName,
                         @Value("${management.endpoints.web.base-path:/actuator}") final String managementBasePath,
                         final UUIDService uuidService) {
        super();
        this.applicationName = applicationName;
        this.managementBasePath = managementBasePath;
        this.uuidService = uuidService;
    }

    @Override
    protected void doFilterInternal(@Nonnull final HttpServletRequest request,
                                    @Nonnull final HttpServletResponse response,
                                    @Nonnull final FilterChain filterChain) throws ServletException, IOException {
        MDC.put(APPLICATION_NAME, applicationName);
        if (isExcludedFromCorrelation(request.getRequestURI())) {
            filterChain.doFilter(request, response);
            return;
        }
        try {
            final String correlationId = correlationIdFrom(request);
            MDC.put(CORRELATION_ID_KEY, correlationId);
            response.setHeader(CORRELATION_ID_KEY, correlationId);
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(CORRELATION_ID_KEY);
        }
    }

    private boolean isExcludedFromCorrelation(final String path) {
        return ROOT_PATH.equals(path)
                || managementBasePath.equals(path)
                || path.startsWith(managementBasePath + ROOT_PATH);
    }

    private String correlationIdFrom(final HttpServletRequest request) {
        final String inbound = request.getHeader(CORRELATION_ID_KEY);
        final String correlationId;
        if (inbound == null || inbound.isBlank()) {
            correlationId = uuidService.randomString();
            log.info("No {} header, generated {}", CORRELATION_ID_KEY, correlationId);
        } else {
            correlationId = inbound;
        }
        return correlationId;
    }
}
