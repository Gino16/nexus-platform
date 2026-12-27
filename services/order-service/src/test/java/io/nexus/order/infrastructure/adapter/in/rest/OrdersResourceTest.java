package io.nexus.order.infrastructure.adapter.in.rest;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.nexus.order.application.model.OrderPage;
import io.nexus.order.application.port.in.GetOrderUseCase;
import io.nexus.order.application.port.in.ListOrdersUseCase;
import io.nexus.order.application.port.in.OrderSearch;
import io.nexus.order.application.port.in.SubmitOrderUseCase;
import io.nexus.order.domain.model.PurchaseOrder;
import io.nexus.order.domain.model.PurchaseOrder.Item;
import io.nexus.order.domain.model.PurchaseOrder.Line;
import io.nexus.order.domain.model.PurchaseOrder.PaymentOutcome;
import io.nexus.order.domain.model.PurchaseOrder.Status;
import io.nexus.order.infrastructure.adapter.in.rest.generated.model.OrderLineRequest;
import io.nexus.order.infrastructure.adapter.in.rest.generated.model.OrderListResponse;
import io.nexus.order.infrastructure.adapter.in.rest.generated.model.OrderRequest;
import io.nexus.order.infrastructure.adapter.in.rest.generated.model.OrderResponse;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.RolesAllowed;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.jboss.resteasy.reactive.RestResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrdersResourceTest {

  @Mock
  SubmitOrderUseCase submitOrder;

  @Mock
  GetOrderUseCase getOrder;

  @Mock
  ListOrdersUseCase listOrders;

  @Mock
  SecurityIdentity securityIdentity;

  @Mock
  JsonWebToken jwt;

  @InjectMocks
  OrdersResource resource;

  @Test
  void submitOrderAcceptsWhenRequestCustomerMatchesJwtSubject() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID productId = UUID.randomUUID();
    OrderRequest request = new OrderRequest(
        customerId,
        OrderRequest.PaymentOutcomeEnum.APPROVED,
        List.of(new OrderLineRequest(productId, 2)));
    PurchaseOrder accepted = sampleOrder(orderId, customerId, productId, 2);
    when(jwt.getSubject()).thenReturn(customerId.toString());
    when(submitOrder.submit(
        orderId, customerId, PaymentOutcome.APPROVED, List.of(new Item(productId, 2))))
        .thenReturn(accepted);

    // Act
    RestResponse<OrderResponse> response = resource.submitOrder(orderId, request);

    // Assert
    assertEquals(RestResponse.Status.ACCEPTED.getStatusCode(), response.getStatus());
    assertNotNull(response.getEntity());
    assertEquals(orderId, response.getEntity().getOrderId());
    assertEquals(customerId, response.getEntity().getCustomerId());
    assertEquals(OrderResponse.StatusEnum.PENDING, response.getEntity().getStatus());
    verify(submitOrder).submit(
        orderId, customerId, PaymentOutcome.APPROVED, List.of(new Item(productId, 2)));
  }

  @Test
  void submitOrderRejectsWhenCustomerIdDoesNotMatchJwtSubject() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID authenticatedCustomerId = UUID.randomUUID();
    UUID otherCustomerId = UUID.randomUUID();
    OrderRequest request = new OrderRequest(
        otherCustomerId,
        OrderRequest.PaymentOutcomeEnum.APPROVED,
        List.of(new OrderLineRequest(UUID.randomUUID(), 1)));
    when(jwt.getSubject()).thenReturn(authenticatedCustomerId.toString());

    // Act & Assert
    assertThrows(ForbiddenException.class, () -> resource.submitOrder(orderId, request));
    verifyNoInteractions(submitOrder);
  }

  @Test
  void submitOrderRejectsWhenJwtSubjectIsMissingOrInvalidUuid() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    OrderRequest request = new OrderRequest(
        customerId,
        OrderRequest.PaymentOutcomeEnum.APPROVED,
        List.of(new OrderLineRequest(UUID.randomUUID(), 1)));
    when(jwt.getSubject()).thenReturn(null, "not-a-uuid");

    // Act & Assert
    assertThrows(ForbiddenException.class, () -> resource.submitOrder(orderId, request));
    assertThrows(ForbiddenException.class, () -> resource.submitOrder(orderId, request));
    verifyNoInteractions(submitOrder);
  }

  @Test
  void getOrderAllowsOwnerCustomer() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID ownerId = UUID.randomUUID();
    PurchaseOrder order = sampleOrder(orderId, ownerId, UUID.randomUUID(), 1);
    when(getOrder.get(orderId)).thenReturn(order);
    when(securityIdentity.hasRole("ADMIN")).thenReturn(false);
    when(jwt.getSubject()).thenReturn(ownerId.toString());

    // Act
    RestResponse<OrderResponse> response = resource.getOrder(orderId);

    // Assert
    assertEquals(RestResponse.Status.OK.getStatusCode(), response.getStatus());
    assertEquals(orderId, response.getEntity().getOrderId());
    assertEquals(ownerId, response.getEntity().getCustomerId());
  }

  @Test
  void getOrderRejectsDifferentCustomer() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID ownerId = UUID.randomUUID();
    UUID otherCustomerId = UUID.randomUUID();
    PurchaseOrder order = sampleOrder(orderId, ownerId, UUID.randomUUID(), 1);
    when(getOrder.get(orderId)).thenReturn(order);
    when(securityIdentity.hasRole("ADMIN")).thenReturn(false);
    when(jwt.getSubject()).thenReturn(otherCustomerId.toString());

    // Act & Assert
    assertThrows(ForbiddenException.class, () -> resource.getOrder(orderId));
  }

  @Test
  void getOrderAllowsAdminToInspectAnyOrder() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID ownerId = UUID.randomUUID();
    PurchaseOrder order = sampleOrder(orderId, ownerId, UUID.randomUUID(), 1);
    when(getOrder.get(orderId)).thenReturn(order);
    when(securityIdentity.hasRole("ADMIN")).thenReturn(true);

    // Act
    RestResponse<OrderResponse> response = resource.getOrder(orderId);

    // Assert
    assertEquals(RestResponse.Status.OK.getStatusCode(), response.getStatus());
    assertEquals(orderId, response.getEntity().getOrderId());
    assertEquals(ownerId, response.getEntity().getCustomerId());
  }

  @Test
  void listOrdersForcesAuthenticatedCustomerWhenCustomerOmitsFilter() {
    // Arrange
    UUID customerId = UUID.randomUUID();
    UUID orderId = UUID.randomUUID();
    OrderSearch expectedSearch = new OrderSearch(0, 20, customerId, null);
    OrderPage page = new OrderPage(
        List.of(sampleOrder(orderId, customerId, UUID.randomUUID(), 1)), 25L, true);
    when(securityIdentity.hasRole("ADMIN")).thenReturn(false);
    when(jwt.getSubject()).thenReturn(customerId.toString());
    when(listOrders.list(expectedSearch)).thenReturn(page);

    // Act
    RestResponse<OrderListResponse> response = resource.listOrders(0, 20, null, null);

    // Assert
    assertEquals(RestResponse.Status.OK.getStatusCode(), response.getStatus());
    assertEquals("true", response.getHeaderString("X-Has-Next"));
    assertEquals(1, response.getEntity().getData().size());
    assertEquals(orderId, response.getEntity().getData().getFirst().getOrderId());
    assertEquals(25L, response.getEntity().getPageData().getTotalRecords());
    verify(listOrders).list(expectedSearch);
  }

  @Test
  void listOrdersRejectsCustomerFilteringByAnotherCustomerId() {
    // Arrange
    UUID customerId = UUID.randomUUID();
    UUID otherCustomerId = UUID.randomUUID();
    when(securityIdentity.hasRole("ADMIN")).thenReturn(false);
    when(jwt.getSubject()).thenReturn(customerId.toString());

    // Act & Assert
    assertThrows(ForbiddenException.class,
        () -> resource.listOrders(0, 20, otherCustomerId, null));
    verifyNoInteractions(listOrders);
  }

  @Test
  void listOrdersAllowsAdminToListAllOrFilterAnyCustomer() {
    // Arrange
    UUID otherCustomerId = UUID.randomUUID();
    OrderSearch allSearch = new OrderSearch(0, 20, null, null);
    OrderSearch filteredSearch = new OrderSearch(0, 20, otherCustomerId, null);
    OrderPage emptyPage = new OrderPage(List.of(), 0L, false);
    when(securityIdentity.hasRole("ADMIN")).thenReturn(true);
    when(listOrders.list(allSearch)).thenReturn(emptyPage);
    when(listOrders.list(filteredSearch)).thenReturn(emptyPage);

    // Act
    RestResponse<OrderListResponse> allResponse = resource.listOrders(0, 20, null, null);
    RestResponse<OrderListResponse> filteredResponse =
        resource.listOrders(0, 20, otherCustomerId, null);

    // Assert
    assertEquals(RestResponse.Status.OK.getStatusCode(), allResponse.getStatus());
    assertEquals(RestResponse.Status.OK.getStatusCode(), filteredResponse.getStatus());
    assertEquals("false", allResponse.getHeaderString("X-Has-Next"));
    assertEquals("false", filteredResponse.getHeaderString("X-Has-Next"));
    verify(listOrders).list(allSearch);
    verify(listOrders).list(filteredSearch);
  }

  @Test
  void declaresExpectedRolesAllowedAnnotations() throws NoSuchMethodException {
    // Arrange
    Method submitMethod = OrdersResource.class.getMethod("submitOrder", UUID.class, OrderRequest.class);
    Method getMethod = OrdersResource.class.getMethod("getOrder", UUID.class);
    Method listMethod = OrdersResource.class.getMethod(
        "listOrders", Integer.class, Integer.class, UUID.class, String.class);

    // Act
    RolesAllowed submitRoles = submitMethod.getAnnotation(RolesAllowed.class);
    RolesAllowed getRoles = getMethod.getAnnotation(RolesAllowed.class);
    RolesAllowed listRoles = listMethod.getAnnotation(RolesAllowed.class);

    // Assert
    assertNotNull(submitRoles);
    assertNotNull(getRoles);
    assertNotNull(listRoles);
    assertArrayEquals(new String[]{"CUSTOMER"}, submitRoles.value());
    assertArrayEquals(new String[]{"CUSTOMER", "ADMIN"}, getRoles.value());
    assertArrayEquals(new String[]{"CUSTOMER", "ADMIN"}, listRoles.value());
  }

  private static PurchaseOrder sampleOrder(UUID orderId, UUID customerId, UUID productId,
      int quantity) {
    return new PurchaseOrder(
        orderId,
        customerId,
        PaymentOutcome.APPROVED,
        OffsetDateTime.now(ZoneOffset.UTC),
        Status.PENDING,
        null,
        List.of(new Line(new Item(productId, quantity), new BigDecimal("10.00"))),
        false,
        null);
  }
}
