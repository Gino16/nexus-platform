package io.nexus.order.infrastructure.adapter.out.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.nexus.order.application.port.out.InventoryPort;
import io.nexus.order.domain.exception.OrderFailure;
import io.nexus.order.domain.exception.OrderFailure.Reason;
import io.nexus.order.domain.model.PurchaseOrder.Item;
import io.nexus.order.infrastructure.adapter.out.http.InventoryRestClient.ReserveRequest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ApplicationScoped
public class InventoryHttpClient implements InventoryPort {

  private static final Logger LOG = LoggerFactory.getLogger(InventoryHttpClient.class);
  private static final String CLIENT_NAME = "inventory-api";

  private final InventoryRestClient client;
  private final HttpResilienceExecutor resilience;

  @Inject
  public InventoryHttpClient(@RestClient InventoryRestClient client,
      HttpResilienceExecutor resilience) {
    this.client = client;
    this.resilience = resilience;
  }

  @Override
  public boolean reserve(UUID orderId, List<Item> items) {
    LOG.info("Requesting inventory reservation: lines={}", items.size());
    try {
      resilience.execute(CLIENT_NAME, () -> client.reserve(orderId, new ReserveRequest(items)));
      LOG.info("Inventory reservation succeeded");
      return true;
    } catch (CallNotPermittedException exception) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE,
          "Inventory service temporarily unavailable (circuit open)", exception);
    } catch (WebApplicationException exception) {
      Response response = exception.getResponse();
      int status = response == null ? 0 : response.getStatus();
      String code = readErrorCodeAndClose(response);
      if ((status == 404 || status == 409)
          && ("STOCK_NOT_FOUND".equals(code) || "INSUFFICIENT_STOCK".equals(code))) {
        LOG.warn("Inventory reservation rejected: code={}", code);
        return false;
      }
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE,
          "Unexpected response from inventory service: " + status, exception);
    } catch (RuntimeException exception) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE,
          "Inventory service unavailable", exception);
    }
  }

  @Override
  public void settle(UUID orderId, boolean approved) {
    String action = approved ? "confirm" : "release";
    LOG.info("Settling inventory reservation: action={}", action);
    try {
      resilience.execute(CLIENT_NAME, () -> {
        if (approved) {
          client.confirm(orderId);
        } else {
          client.release(orderId);
        }
      });
      LOG.info("Inventory reservation settled: action={}", action);
    } catch (CallNotPermittedException exception) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE,
          "Inventory service temporarily unavailable (circuit open)", exception);
    } catch (WebApplicationException exception) {
      int status = readStatusAndClose(exception);
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE,
          "Unexpected response from inventory service: " + status, exception);
    } catch (RuntimeException exception) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE,
          "Inventory service unavailable", exception);
    }
  }

  private static int readStatusAndClose(WebApplicationException exception) {
    Response response = exception.getResponse();
    if (response == null) {
      return 0;
    }
    try (response) {
      return response.getStatus();
    }
  }

  private static String readErrorCodeAndClose(Response response) {
    if (response == null) {
      return "";
    }
    try (response) {
      ErrorPayload error = response.readEntity(ErrorPayload.class);
      return error == null || error.code() == null ? "" : error.code();
    } catch (RuntimeException ignored) {
      return "";
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  private record ErrorPayload(String code) {}
}
