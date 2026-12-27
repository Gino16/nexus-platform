package io.nexus.inventory.infrastructure.adapter.in.rest;

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.ext.Provider;
import java.util.UUID;
import org.slf4j.MDC;

@Provider
public class CorrelationIdFilter implements ContainerRequestFilter, ContainerResponseFilter {

  public static final String HEADER = "X-Correlation-Id";
  public static final String MDC_KEY = "correlationId";

  @Override
  public void filter(ContainerRequestContext requestContext) {
    String incoming = requestContext.getHeaderString(HEADER);
    String correlationId = incoming == null || incoming.isBlank() || incoming.trim().length() > 128
        ? UUID.randomUUID().toString()
        : incoming.trim();
    requestContext.setProperty(MDC_KEY, correlationId);
    MDC.put(MDC_KEY, correlationId);
  }

  @Override
  public void filter(ContainerRequestContext requestContext,
      ContainerResponseContext responseContext) {
    Object stored = requestContext.getProperty(MDC_KEY);
    String correlationId = stored instanceof String value ? value : MDC.get(MDC_KEY);
    if (correlationId != null && !correlationId.isBlank()) {
      responseContext.getHeaders().putSingle(HEADER, correlationId);
    }
    MDC.remove(MDC_KEY);
  }
}
