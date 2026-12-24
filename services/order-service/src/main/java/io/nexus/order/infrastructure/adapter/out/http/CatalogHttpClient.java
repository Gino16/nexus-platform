package io.nexus.order.infrastructure.adapter.out.http;

import com.fasterxml.jackson.databind.JsonNode;
import io.nexus.order.application.port.out.CatalogPort;
import io.nexus.order.domain.exception.OrderFailure;
import io.nexus.order.domain.exception.OrderFailure.Reason;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.UUID;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ApplicationScoped
public class CatalogHttpClient implements CatalogPort {

  private static final Logger LOG = LoggerFactory.getLogger(CatalogHttpClient.class);

  private final HttpJsonClient http;
  private final String catalogUrl;

  @Inject
  public CatalogHttpClient(HttpJsonClient http,
      @ConfigProperty(name = "nexus.catalog-url") String catalogUrl) {
    this.http = http;
    this.catalogUrl = catalogUrl;
  }

  @Override
  public BigDecimal activePrice(UUID productId) {
    LOG.info("Requesting active price from catalog: productId={}", productId);
    var response = http.send(catalogUrl + "/products/" + productId, "GET", null);
    if (response.statusCode() == 404) {
      LOG.warn("Active product not found in catalog: productId={}", productId);
      throw new OrderFailure(Reason.INVALID_ORDER, "Active product not found: " + productId);
    }
    http.requireOk(response);
    JsonNode price = http.body(response).path("price");
    if (!price.isNumber() || price.decimalValue().signum() < 0) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE, "Catalog returned an invalid product price");
    }
    try {
      BigDecimal resolved = new BigDecimal(price.asText()).setScale(2);
      LOG.info("Resolved active price from catalog: productId={}, price={}", productId, resolved);
      return resolved;
    } catch (ArithmeticException exception) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE, "Catalog returned an invalid product price", exception);
    }
  }
}
