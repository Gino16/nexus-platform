package io.nexus.order.infrastructure.adapter.out.http;

import io.nexus.order.application.port.out.InventoryPort;
import io.nexus.order.domain.model.PurchaseOrder.Item;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ApplicationScoped
public class InventoryHttpClient implements InventoryPort {

  private static final Logger LOG = LoggerFactory.getLogger(InventoryHttpClient.class);

  private final HttpJsonClient http;
  private final String inventoryUrl;

  @Inject
  public InventoryHttpClient(HttpJsonClient http,
      @ConfigProperty(name = "nexus.inventory-url") String inventoryUrl) {
    this.http = http;
    this.inventoryUrl = inventoryUrl;
  }

  @Override
  public boolean reserve(UUID orderId, List<Item> items) {
    LOG.info("Requesting inventory reservation: lines={}", items.size());
    var response = http.send(inventoryUrl + "/reservations/" + orderId, "PUT", Map.of("lines", items));
    if (response.statusCode() == 404 || response.statusCode() == 409) {
      String code = http.body(response).path("code").asText();
      if ("STOCK_NOT_FOUND".equals(code) || "INSUFFICIENT_STOCK".equals(code)) {
        LOG.warn("Inventory reservation rejected: code={}", code);
        return false;
      }
    }
    http.requireOk(response);
    LOG.info("Inventory reservation succeeded");
    return true;
  }

  @Override
  public void settle(UUID orderId, boolean approved) {
    String action = approved ? "confirm" : "release";
    LOG.info("Settling inventory reservation: action={}", action);
    http.requireOk(http.send(inventoryUrl + "/reservations/" + orderId + "/" + action, "PUT", null));
    LOG.info("Inventory reservation settled: action={}", action);
  }
}
