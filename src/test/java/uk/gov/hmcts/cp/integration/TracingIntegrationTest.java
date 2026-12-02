package uk.gov.hmcts.cp.integration;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import uk.gov.hmcts.cp.clients.CourtScheduleClient;
import uk.gov.hmcts.cp.filters.tracing.UUIDService;
import uk.gov.hmcts.cp.helper.JwtHelper;
import uk.gov.hmcts.cp.services.CaseUrnMapperService;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.hmcts.cp.filters.tracing.TracingFilter.CORRELATION_ID_KEY;

class TracingIntegrationTest extends IntegrationTestBase {

    private static final int BACKEND_PORT = 8081;
    private static final String CASE_URN = "ABCD1234567";
    private static final String CASE_ID = "7a2e94c4-38af-43dd-906b-40d632d159b0";
    private static final String CLIENT_ID = "33333333-3333-3333-3333-333333333333";
    private static final String INBOUND_ID = "caller-supplied-correlation-id";
    private static final String GENERATED_ID = "00000000-0000-0000-0000-000000000003";

    @MockitoBean
    private UUIDService uuidService;

    private WireMockServer wireMockServer;
    private final ListAppender<ILoggingEvent> backendCallLogs = new MdcCapturingListAppender();

    @BeforeEach
    void beforeEach() {
        wireMockServer = new WireMockServer(WireMockConfiguration.options().port(BACKEND_PORT));
        wireMockServer.start();
        WireMock.configureFor("localhost", BACKEND_PORT);
        backendCallLogs.start();
        backendCallLogger(CaseUrnMapperService.class).addAppender(backendCallLogs);
        backendCallLogger(CourtScheduleClient.class).addAppender(backendCallLogs);
    }

    @AfterEach
    void afterEach() {
        backendCallLogger(CaseUrnMapperService.class).detachAppender(backendCallLogs);
        backendCallLogger(CourtScheduleClient.class).detachAppender(backendCallLogs);
        wireMockServer.stop();
    }

    @Test
    void inbound_correlation_id_should_reach_response_logs_and_both_backend_calls() throws Exception {
        stubBackends();

        final MvcResult result = mockMvc.perform(courtScheduleRequest().header(CORRELATION_ID_KEY, INBOUND_ID))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getHeader(CORRELATION_ID_KEY)).isEqualTo(INBOUND_ID);
        assertBackendCallsLoggedWith(INBOUND_ID);
        assertBothBackendsReceived(INBOUND_ID);
    }

    @Test
    void missing_correlation_id_should_be_generated_and_reach_response_logs_and_both_backend_calls() throws Exception {
        when(uuidService.randomString()).thenReturn(GENERATED_ID);
        stubBackends();

        final MvcResult result = mockMvc.perform(courtScheduleRequest())
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getHeader(CORRELATION_ID_KEY)).isEqualTo(GENERATED_ID);
        assertBackendCallsLoggedWith(GENERATED_ID);
        assertBothBackendsReceived(GENERATED_ID);
    }

    @Test
    void blank_correlation_id_should_be_replaced_by_a_generated_one() throws Exception {
        when(uuidService.randomString()).thenReturn(GENERATED_ID);
        stubBackends();

        final MvcResult result = mockMvc.perform(courtScheduleRequest().header(CORRELATION_ID_KEY, " "))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getHeader(CORRELATION_ID_KEY)).isEqualTo(GENERATED_ID);
        assertBothBackendsReceived(GENERATED_ID);
    }

    @Test
    void request_rejected_for_missing_token_should_still_carry_the_correlation_id() throws Exception {
        final MvcResult result = mockMvc.perform(get("/case/{case_urn}/courtschedule", CASE_URN)
                        .accept(MediaType.APPLICATION_JSON)
                        .header(CORRELATION_ID_KEY, INBOUND_ID))
                .andExpect(status().isUnauthorized())
                .andReturn();

        assertThat(result.getResponse().getHeader(CORRELATION_ID_KEY)).isEqualTo(INBOUND_ID);
    }

    private MockHttpServletRequestBuilder courtScheduleRequest() {
        return get("/case/{case_urn}/courtschedule", CASE_URN)
                .accept(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, JwtHelper.bearerTokenWithAzp(CLIENT_ID));
    }

    private void stubBackends() throws IOException, URISyntaxException {
        stubFor(WireMock.get(urlEqualTo(caseMapperPath()))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"caseUrn\":\"" + CASE_URN + "\", \"caseId\":\"" + CASE_ID + "\"}")));
        stubFor(WireMock.get(urlEqualTo(hearingsPath()))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody(readResource("cp_allocated_response.json"))));
    }

    private void assertBothBackendsReceived(final String correlationId) {
        verify(1, getRequestedFor(urlEqualTo(caseMapperPath()))
                .withHeader(CORRELATION_ID_KEY, WireMock.equalTo(correlationId)));
        verify(1, getRequestedFor(urlEqualTo(hearingsPath()))
                .withHeader(CORRELATION_ID_KEY, WireMock.equalTo(correlationId)));
    }

    private void assertBackendCallsLoggedWith(final String correlationId) {
        final List<ILoggingEvent> events = backendCallLogs.list;
        assertThat(events)
                .extracting(ILoggingEvent::getLoggerName)
                .contains(CaseUrnMapperService.class.getName(), CourtScheduleClient.class.getName());
        assertThat(events)
                .allSatisfy(event -> assertThat(event.getMDCPropertyMap()).containsEntry(CORRELATION_ID_KEY, correlationId));
    }

    private String caseMapperPath() {
        return appProperties.getCaseMapperPath() + "/" + CASE_URN;
    }

    private String hearingsPath() {
        return appProperties.getHearingsPath() + "?caseId=" + CASE_ID;
    }

    private static Logger backendCallLogger(final Class<?> type) {
        return (Logger) LoggerFactory.getLogger(type);
    }

    private String readResource(final String name) throws IOException, URISyntaxException {
        final URL resource = getClass().getClassLoader().getResource(name);
        return Files.readString(Path.of(resource.toURI()));
    }

    /** Keeps each event's MDC as it was when logged, before the filter removes the correlation ID. */
    private static final class MdcCapturingListAppender extends ListAppender<ILoggingEvent> {
        @Override
        protected void append(final ILoggingEvent event) {
            event.prepareForDeferredProcessing();
            super.append(event);
        }
    }
}
