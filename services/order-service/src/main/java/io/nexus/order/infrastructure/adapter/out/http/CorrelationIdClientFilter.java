package io.nexus.order.infrastructure.adapter.out.http;

import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import java.util.UUID;
import org.slf4j.MDC;

public class CorrelationIdClientFilter implements ClientRequestFilter {

  public static final String HEADER = "X-Correlation-Id";

  @Override
  public void filter(ClientRequestContext requestContext) {
    String correlationId = MDC.get("correlationId");
    if (correlationId == null || correlationId.isBlank()) {
      correlationId = MDC.get("orderId");
    }
    if (correlationId == null || correlationId.isBlank()) {
      correlationId = UUID.randomUUID().toString();
    }
    requestContext.getHeaders().putSingle(HEADER, correlationId);
  }
}
