package io.nexus.order.infrastructure.adapter.out.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.math.BigDecimal;
import java.util.UUID;
import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

@RegisterRestClient(configKey = "catalog-api")
@RegisterProvider(CorrelationIdClientFilter.class)
@Path("/products")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public interface CatalogRestClient {

  @GET
  @Path("/{productId}")
  CatalogProductDto getProduct(@PathParam("productId") UUID productId);

  @JsonIgnoreProperties(ignoreUnknown = true)
  record CatalogProductDto(UUID id, BigDecimal price) {}
}
