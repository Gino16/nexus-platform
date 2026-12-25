package io.nexus.order.infrastructure.adapter.out.http;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.nexus.order.application.port.out.CatalogPort;
import io.nexus.order.domain.exception.OrderFailure;
import io.nexus.order.domain.exception.OrderFailure.Reason;
import io.nexus.order.infrastructure.adapter.out.http.CatalogRestClient.CatalogProductDto;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ApplicationScoped
public class CatalogHttpClient implements CatalogPort {

  private static final Logger LOG = LoggerFactory.getLogger(CatalogHttpClient.class);
  private static final String CLIENT_NAME = "catalog-api";

  private final CatalogRestClient client;
  private final HttpResilienceExecutor resilience;

  @Inject
  public CatalogHttpClient(@RestClient CatalogRestClient client,
      HttpResilienceExecutor resilience) {
    this.client = client;
    this.resilience = resilience;
  }

  @Override
  public BigDecimal activePrice(UUID productId) {
    LOG.info("Requesting active price from catalog: productId={}", productId);
    CatalogProductDto product;
    try {
      product = resilience.execute(CLIENT_NAME, () -> client.getProduct(productId));
    } catch (CallNotPermittedException exception) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE,
          "Catalog service temporarily unavailable (circuit open)", exception);
    } catch (WebApplicationException exception) {
      int status = readStatusAndClose(exception);
      if (status == 404) {
        LOG.warn("Active product not found in catalog: productId={}", productId);
        throw new OrderFailure(Reason.INVALID_ORDER, "Active product not found: " + productId);
      }
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE,
          "Unexpected response from catalog service: " + status, exception);
    } catch (RuntimeException exception) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE, "Catalog service unavailable", exception);
    }

    if (product == null || product.price() == null || product.price().signum() < 0) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE,
          "Catalog returned an invalid product price");
    }
    try {
      BigDecimal resolved = product.price().setScale(2, RoundingMode.UNNECESSARY);
      LOG.info("Resolved active price from catalog: productId={}, price={}", productId, resolved);
      return resolved;
    } catch (ArithmeticException exception) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE,
          "Catalog returned an invalid product price", exception);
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
}
