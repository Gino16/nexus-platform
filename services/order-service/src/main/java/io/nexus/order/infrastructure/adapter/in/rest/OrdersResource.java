package io.nexus.order.infrastructure.adapter.in.rest;

import io.nexus.order.application.model.OrderPage;
import io.nexus.order.application.port.in.GetOrderUseCase;
import io.nexus.order.application.port.in.ListOrdersUseCase;
import io.nexus.order.application.port.in.OrderSearch;
import io.nexus.order.application.port.in.SubmitOrderUseCase;
import io.nexus.order.domain.exception.OrderFailure;
import io.nexus.order.domain.model.PurchaseOrder;
import io.nexus.order.infrastructure.adapter.in.rest.generated.api.OrdersApi;
import io.nexus.order.infrastructure.adapter.in.rest.generated.model.OrderLineResponse;
import io.nexus.order.infrastructure.adapter.in.rest.generated.model.OrderListResponse;
import io.nexus.order.infrastructure.adapter.in.rest.generated.model.OrderRequest;
import io.nexus.order.infrastructure.adapter.in.rest.generated.model.OrderResponse;
import io.nexus.order.infrastructure.adapter.in.rest.generated.model.PageData;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.jboss.resteasy.reactive.RestResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@RequestScoped
public class OrdersResource implements OrdersApi {

  private static final Logger LOG = LoggerFactory.getLogger(OrdersResource.class);
  private static final String ROLE_ADMIN = "ADMIN";
  private static final String ROLE_CUSTOMER = "CUSTOMER";

  private final SubmitOrderUseCase submitOrder;
  private final GetOrderUseCase getOrder;
  private final ListOrdersUseCase listOrders;
  private final SecurityIdentity securityIdentity;
  private final JsonWebToken jwt;

  @Inject
  public OrdersResource(SubmitOrderUseCase submitOrder, GetOrderUseCase getOrder,
      ListOrdersUseCase listOrders, SecurityIdentity securityIdentity, JsonWebToken jwt) {
    this.submitOrder = submitOrder;
    this.getOrder = getOrder;
    this.listOrders = listOrders;
    this.securityIdentity = securityIdentity;
    this.jwt = jwt;
  }

  @Override
  @RolesAllowed(ROLE_CUSTOMER)
  public RestResponse<OrderResponse> submitOrder(UUID orderId, OrderRequest request) {
    try (var ignored = MDC.putCloseable("orderId", orderId.toString())) {
      UUID authenticatedCustomerId = requireSubjectUuid();
      if (!authenticatedCustomerId.equals(request.getCustomerId())) {
        LOG.warn("Rejected order submission due to customerId mismatch: tokenSub={}, requestCustomerId={}",
            authenticatedCustomerId, request.getCustomerId());
        throw new ForbiddenException("customerId must match the authenticated customer");
      }

      LOG.info("Received order submission: customerId={}, paymentOutcome={}, lines={}",
          authenticatedCustomerId, request.getPaymentOutcome(),
          request.getLines() == null ? 0 : request.getLines().size());
      var lines = request.getLines().stream().map(line -> {
        if (line == null || line.getQuantity() == null) {
          throw new OrderFailure(OrderFailure.Reason.INVALID_ORDER, "Each line requires a product and quantity");
        }
        return new PurchaseOrder.Item(line.getProductId(), line.getQuantity());
      }).toList();
      var order = submitOrder.submit(orderId, authenticatedCustomerId,
          PurchaseOrder.PaymentOutcome.valueOf(request.getPaymentOutcome().name()), lines);
      LOG.info("Order accepted: status={}, total={}", order.status(), order.total());
      return RestResponse.status(RestResponse.Status.ACCEPTED, toResponse(order));
    }
  }

  @Override
  @RolesAllowed({ROLE_CUSTOMER, ROLE_ADMIN})
  public RestResponse<OrderResponse> getOrder(UUID orderId) {
    try (var ignored = MDC.putCloseable("orderId", orderId.toString())) {
      var order = getOrder.get(orderId);
      if (!isAdmin() && !order.customerId().equals(requireSubjectUuid())) {
        LOG.warn("Rejected cross-customer order read: orderOwner={}, caller={}",
            order.customerId(), jwt.getSubject());
        throw new ForbiddenException("You do not have permission to access this order");
      }
      LOG.debug("Order retrieved: status={}", order.status());
      return RestResponse.ok(toResponse(order));
    }
  }

  @Override
  @RolesAllowed({ROLE_CUSTOMER, ROLE_ADMIN})
  public RestResponse<OrderListResponse> listOrders(Integer page, Integer size, UUID customerId,
      String status) {
    int resolvedPage = page == null ? 0 : page;
    int resolvedSize = size == null ? 20 : size;
    PurchaseOrder.Status parsedStatus = parseStatus(status);
    UUID effectiveCustomerId = resolveCustomerFilter(customerId);
    OrderSearch search = new OrderSearch(resolvedPage, resolvedSize, effectiveCustomerId, parsedStatus);

    OrderPage result = listOrders.list(search);
    List<OrderResponse> orders = result.orders().stream()
        .map(OrdersResource::toResponse)
        .toList();
    PageData pageData = new PageData(search.page() + 1, result.totalRecords(), result.hasNext());
    LOG.debug("Listed orders: page={}, size={}, customerId={}, status={}, returned={}, total={}",
        search.page(), search.size(), effectiveCustomerId, parsedStatus, orders.size(), result.totalRecords());
    return RestResponse.ResponseBuilder.ok(new OrderListResponse(orders, pageData))
        .header("X-Has-Next", Boolean.toString(result.hasNext()))
        .build();
  }

  private boolean isAdmin() {
    return securityIdentity.hasRole(ROLE_ADMIN);
  }

  private UUID resolveCustomerFilter(UUID requestedCustomerId) {
    if (isAdmin()) {
      return requestedCustomerId;
    }
    UUID authenticatedCustomerId = requireSubjectUuid();
    if (requestedCustomerId != null && !authenticatedCustomerId.equals(requestedCustomerId)) {
      LOG.warn("Rejected cross-customer order listing: tokenSub={}, requestedCustomerId={}",
          authenticatedCustomerId, requestedCustomerId);
      throw new ForbiddenException("Customers can only list their own orders");
    }
    return authenticatedCustomerId;
  }

  private UUID requireSubjectUuid() {
    String subject = jwt.getSubject();
    if (subject == null || subject.isBlank()) {
      throw new ForbiddenException("Authenticated token is missing subject claim");
    }
    try {
      return UUID.fromString(subject);
    } catch (IllegalArgumentException exception) {
      throw new ForbiddenException("Authenticated token subject is not a valid UUID");
    }
  }

  private static PurchaseOrder.Status parseStatus(String status) {
    if (status == null || status.isBlank()) {
      return null;
    }
    try {
      return PurchaseOrder.Status.valueOf(status.trim());
    } catch (IllegalArgumentException exception) {
      throw new OrderFailure(OrderFailure.Reason.INVALID_ORDER, "Invalid order status: " + status);
    }
  }

  private static OrderResponse toResponse(PurchaseOrder order) {
    var lines = order.lines().stream().map(line -> new OrderLineResponse(line.item().productId(),
        line.item().quantity(), line.unitPrice())).toList();
    return new OrderResponse(order.id(), order.customerId(),
        OrderResponse.StatusEnum.valueOf(order.status().name()), order.total(), order.createdAt(), lines)
        .rejectionReason(order.rejectionReason());
  }
}
