package uk.gov.hmcts.cp.filters.tracing;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.cp.filters.tracing.TracingFilter.APPLICATION_NAME;
import static uk.gov.hmcts.cp.filters.tracing.TracingFilter.CORRELATION_ID_KEY;

@ExtendWith(MockitoExtension.class)
class TracingFilterTest {

    private static final String APP_NAME = "myAppName";
    private static final String MANAGEMENT_BASE_PATH = "/actuator";
    private static final String INBOUND_ID = "inbound-correlation-id";
    private static final String GENERATED_ID = "00000000-0000-0000-0000-000000000001";
    private static final String API_PATH = "/case/ABCD1234567/courtschedule";

    @Mock
    private UUIDService uuidService;
    @Mock
    private FilterChain filterChain;

    private final Map<String, String> mdcInChain = new HashMap<>();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void present_header_should_be_put_in_mdc_and_response_unchanged() throws ServletException, IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", API_PATH);
        request.addHeader(CORRELATION_ID_KEY, INBOUND_ID);
        final MockHttpServletResponse response = new MockHttpServletResponse();
        captureMdcInChain();

        tracingFilter().doFilter(request, response, filterChain);

        assertThat(mdcInChain).containsEntry(CORRELATION_ID_KEY, INBOUND_ID);
        assertThat(response.getHeader(CORRELATION_ID_KEY)).isEqualTo(INBOUND_ID);
        verifyNoInteractions(uuidService);
    }

    @Test
    void missing_header_should_generate_one_id_for_mdc_and_response() throws ServletException, IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", API_PATH);
        final MockHttpServletResponse response = new MockHttpServletResponse();
        when(uuidService.randomString()).thenReturn(GENERATED_ID);
        captureMdcInChain();

        tracingFilter().doFilter(request, response, filterChain);

        assertThat(mdcInChain).containsEntry(CORRELATION_ID_KEY, GENERATED_ID);
        assertThat(response.getHeader(CORRELATION_ID_KEY)).isEqualTo(GENERATED_ID);
    }

    @Test
    void blank_header_should_generate_one_id_for_mdc_and_response() throws ServletException, IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", API_PATH);
        request.addHeader(CORRELATION_ID_KEY, "  ");
        final MockHttpServletResponse response = new MockHttpServletResponse();
        when(uuidService.randomString()).thenReturn(GENERATED_ID);
        captureMdcInChain();

        tracingFilter().doFilter(request, response, filterChain);

        assertThat(mdcInChain).containsEntry(CORRELATION_ID_KEY, GENERATED_ID);
        assertThat(response.getHeader(CORRELATION_ID_KEY)).isEqualTo(GENERATED_ID);
    }

    @Test
    void correlation_id_should_be_removed_from_mdc_after_the_request() throws ServletException, IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", API_PATH);
        request.addHeader(CORRELATION_ID_KEY, INBOUND_ID);

        tracingFilter().doFilter(request, new MockHttpServletResponse(), filterChain);

        assertThat(MDC.get(CORRELATION_ID_KEY)).isNull();
    }

    @Test
    void application_name_should_be_put_in_mdc() throws ServletException, IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", API_PATH);
        request.addHeader(CORRELATION_ID_KEY, INBOUND_ID);
        captureMdcInChain();

        tracingFilter().doFilter(request, new MockHttpServletResponse(), filterChain);

        assertThat(mdcInChain).containsEntry(APPLICATION_NAME, APP_NAME);
    }

    @Test
    void management_path_should_not_get_a_correlation_id() throws ServletException, IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", MANAGEMENT_BASE_PATH + "/health");
        final MockHttpServletResponse response = new MockHttpServletResponse();
        captureMdcInChain();

        tracingFilter().doFilter(request, response, filterChain);

        assertThat(mdcInChain).doesNotContainKey(CORRELATION_ID_KEY).containsEntry(APPLICATION_NAME, APP_NAME);
        assertThat(response.getHeader(CORRELATION_ID_KEY)).isNull();
        verifyNoInteractions(uuidService);
    }

    @Test
    void root_path_should_not_get_a_correlation_id() throws ServletException, IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/");
        final MockHttpServletResponse response = new MockHttpServletResponse();

        tracingFilter().doFilter(request, response, filterChain);

        assertThat(response.getHeader(CORRELATION_ID_KEY)).isNull();
        verify(filterChain).doFilter(request, response);
        verifyNoInteractions(uuidService);
    }

    @Test
    void path_that_only_starts_like_the_management_path_should_get_a_correlation_id() throws ServletException, IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", MANAGEMENT_BASE_PATH + "-other");
        request.addHeader(CORRELATION_ID_KEY, INBOUND_ID);
        final MockHttpServletResponse response = new MockHttpServletResponse();

        tracingFilter().doFilter(request, response, filterChain);

        assertThat(response.getHeader(CORRELATION_ID_KEY)).isEqualTo(INBOUND_ID);
    }

    private TracingFilter tracingFilter() {
        return new TracingFilter(APP_NAME, MANAGEMENT_BASE_PATH, uuidService);
    }

    private void captureMdcInChain() throws ServletException, IOException {
        doAnswer(invocation -> {
            mdcInChain.putAll(MDC.getCopyOfContextMap());
            return null;
        }).when(filterChain).doFilter(any(), any());
    }
}
