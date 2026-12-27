package io.nexus.order.infrastructure.adapter.in.rest;

import io.nexus.order.domain.exception.OrderFailure;
import io.quarkus.security.ForbiddenException;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OrderExceptionMapper {

  private static final Logger LOG = LoggerFactory.getLogger(OrderExceptionMapper.class);

  @ServerExceptionMapper
  Response map(OrderFailure exception) {
    LOG.warn("Order request failed: reason={}, message={}", exception.reason(), exception.getMessage());
    var status = switch (exception.reason()) {
      case INVALID_ORDER -> Response.Status.BAD_REQUEST;
      case ORDER_NOT_FOUND -> Response.Status.NOT_FOUND;
      case ORDER_CONFLICT -> Response.Status.CONFLICT;
      case DEPENDENCY_UNAVAILABLE -> Response.Status.SERVICE_UNAVAILABLE;
    };
    return Response.status(status).type("application/json")
        .entity(Map.of("code", exception.reason().name(), "message", exception.getMessage(),
            "details", List.of())).build();
  }

  @ServerExceptionMapper
  Response map(ForbiddenException exception) {
    String message = exception.getMessage() == null || exception.getMessage().isBlank()
        ? "Forbidden"
        : exception.getMessage();
    LOG.warn("Order access denied: message={}", message);
    return Response.status(Response.Status.FORBIDDEN).type("application/json")
        .entity(Map.of("code", "FORBIDDEN", "message", message, "details", List.of()))
        .build();
  }
}
