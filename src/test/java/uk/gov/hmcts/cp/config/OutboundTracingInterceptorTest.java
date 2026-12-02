package uk.gov.hmcts.cp.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import uk.gov.hmcts.cp.filters.tracing.UUIDService;

import java.io.IOException;
import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.cp.filters.tracing.TracingFilter.CORRELATION_ID_KEY;

@ExtendWith(MockitoExtension.class)
class OutboundTracingInterceptorTest {

    private static final String MDC_ID = "mdc-correlation-id";
    private static final String GENERATED_ID = "00000000-0000-0000-0000-000000000002";
    private static final byte[] BODY = new byte[0];

    @Mock
    private UUIDService uuidService;
    @Mock
    private ClientHttpRequestExecution execution;

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void should_send_the_correlation_id_from_mdc() throws IOException {
        MDC.put(CORRELATION_ID_KEY, MDC_ID);
        final MockClientHttpRequest request = backendRequest();
        final MockClientHttpResponse backendResponse = new MockClientHttpResponse();
        when(execution.execute(request, BODY)).thenReturn(backendResponse);

        final var response = interceptor().intercept(request, BODY, execution);

        assertThat(request.getHeaders().get(CORRELATION_ID_KEY)).containsExactly(MDC_ID);
        assertThat(response).isSameAs(backendResponse);
        verifyNoInteractions(uuidService);
    }

    @Test
    void should_generate_and_keep_an_id_when_mdc_is_empty() throws IOException {
        when(uuidService.randomString()).thenReturn(GENERATED_ID);
        final MockClientHttpRequest request = backendRequest();

        interceptor().intercept(request, BODY, execution);

        assertThat(request.getHeaders().get(CORRELATION_ID_KEY)).containsExactly(GENERATED_ID);
        assertThat(MDC.get(CORRELATION_ID_KEY)).isEqualTo(GENERATED_ID);
        verify(execution).execute(request, BODY);
    }

    @Test
    void should_generate_and_keep_an_id_when_mdc_is_blank() throws IOException {
        MDC.put(CORRELATION_ID_KEY, " ");
        when(uuidService.randomString()).thenReturn(GENERATED_ID);
        final MockClientHttpRequest request = backendRequest();

        interceptor().intercept(request, BODY, execution);

        assertThat(request.getHeaders().get(CORRELATION_ID_KEY)).containsExactly(GENERATED_ID);
        assertThat(MDC.get(CORRELATION_ID_KEY)).isEqualTo(GENERATED_ID);
    }

    @Test
    void should_replace_a_correlation_id_already_on_the_request() throws IOException {
        MDC.put(CORRELATION_ID_KEY, MDC_ID);
        final MockClientHttpRequest request = backendRequest();
        request.getHeaders().set(CORRELATION_ID_KEY, "stale-id");

        interceptor().intercept(request, BODY, execution);

        assertThat(request.getHeaders().get(CORRELATION_ID_KEY)).containsExactly(MDC_ID);
    }

    private OutboundTracingInterceptor interceptor() {
        return new OutboundTracingInterceptor(uuidService);
    }

    private static MockClientHttpRequest backendRequest() {
        return new MockClientHttpRequest(HttpMethod.GET, URI.create("http://backend.test/path"));
    }
}
