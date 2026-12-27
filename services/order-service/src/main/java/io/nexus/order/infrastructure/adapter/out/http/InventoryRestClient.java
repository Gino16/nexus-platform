package io.nexus.order.infrastructure.adapter.out.http;

import io.nexus.order.domain.model.PurchaseOrder;
import io.quarkus.oidc.client.filter.OidcClientFilter;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

@RegisterRestClient(configKey = "inventory-api")
@RegisterProvider(CorrelationIdClientFilter.class)
@OidcClientFilter
@Path("/reservations")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public interface InventoryRestClient {

  @PUT
  @Path("/{orderId}")
  void reserve(@PathParam("orderId") UUID orderId, ReserveRequest request);

  @PUT
  @Path("/{orderId}/confirm")
  void confirm(@PathParam("orderId") UUID orderId);

  @PUT
  @Path("/{orderId}/release")
  void release(@PathParam("orderId") UUID orderId);

  record ReserveRequest(List<PurchaseOrder.Item> lines) {}
}
