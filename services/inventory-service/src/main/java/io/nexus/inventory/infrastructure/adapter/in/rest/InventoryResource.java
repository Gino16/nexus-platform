package io.nexus.inventory.infrastructure.adapter.in.rest;

import io.nexus.inventory.application.port.in.ManageReservationUseCase;
import io.nexus.inventory.application.port.in.ManageStockUseCase;
import io.nexus.inventory.domain.exception.InventoryException;
import io.nexus.inventory.domain.model.Reservation;
import io.nexus.inventory.domain.model.Stock;
import io.nexus.inventory.infrastructure.adapter.in.rest.generated.api.InventoryApi;
import io.nexus.inventory.infrastructure.adapter.in.rest.generated.model.AdjustStockRequest;
import io.nexus.inventory.infrastructure.adapter.in.rest.generated.model.RegisterStockRequest;
import io.nexus.inventory.infrastructure.adapter.in.rest.generated.model.ReservationLine;
import io.nexus.inventory.infrastructure.adapter.in.rest.generated.model.ReservationResponse;
import io.nexus.inventory.infrastructure.adapter.in.rest.generated.model.ReserveStockRequest;
import io.nexus.inventory.infrastructure.adapter.in.rest.generated.model.StockResponse;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import java.util.UUID;
import org.jboss.resteasy.reactive.RestResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@RequestScoped
public class InventoryResource implements InventoryApi {

  private static final Logger LOG = LoggerFactory.getLogger(InventoryResource.class);

  private final ManageStockUseCase stockUseCase;
  private final ManageReservationUseCase reservationUseCase;

  @Inject
  public InventoryResource(ManageStockUseCase stockUseCase,
      ManageReservationUseCase reservationUseCase) {
    this.stockUseCase = stockUseCase;
    this.reservationUseCase = reservationUseCase;
  }

  @Override
  @RolesAllowed("ADMIN")
  public RestResponse<StockResponse> registerStock(RegisterStockRequest request) {
    Stock stock = stockUseCase.register(request.getProductId(), request.getQuantity());
    LOG.info("Registered stock: productId={}, available={}", stock.productId(), stock.available());
    return RestResponse.status(RestResponse.Status.CREATED, toResponse(stock));
  }

  @Override
  @RolesAllowed("ADMIN")
  public RestResponse<StockResponse> getStock(UUID productId) {
    Stock stock = stockUseCase.getStock(productId);
    LOG.debug("Retrieved stock: productId={}, available={}, reserved={}",
        stock.productId(), stock.available(), stock.reserved());
    return RestResponse.ok(toResponse(stock));
  }

  @Override
  @RolesAllowed("ADMIN")
  public RestResponse<StockResponse> adjustStock(UUID productId, AdjustStockRequest request) {
    Stock stock = stockUseCase.adjust(productId, request.getDelta());
    LOG.info("Adjusted stock: productId={}, delta={}, available={}, reserved={}",
        stock.productId(), request.getDelta(), stock.available(), stock.reserved());
    return RestResponse.ok(toResponse(stock));
  }

  @Override
  @RolesAllowed({"ADMIN", "ORDER_SERVICE"})
  public RestResponse<ReservationResponse> reserveStock(UUID orderId, ReserveStockRequest request) {
    try (var ignored = MDC.putCloseable("orderId", orderId.toString())) {
      LOG.info("Reserving stock for order: lines={}",
          request.getLines() == null ? 0 : request.getLines().size());
      var lines = request.getLines().stream().map(InventoryResource::toLine).toList();
      Reservation reservation = reservationUseCase.reserve(orderId, lines);
      LOG.info("Stock reservation completed: status={}, lines={}",
          reservation.status(), reservation.lines().size());
      return RestResponse.ok(toResponse(reservation));
    }
  }

  @Override
  @RolesAllowed({"ADMIN", "ORDER_SERVICE"})
  public RestResponse<ReservationResponse> getReservation(UUID orderId) {
    try (var ignored = MDC.putCloseable("orderId", orderId.toString())) {
      Reservation reservation = reservationUseCase.getReservation(orderId);
      LOG.debug("Retrieved reservation: status={}", reservation.status());
      return RestResponse.ok(toResponse(reservation));
    }
  }

  @Override
  @RolesAllowed({"ADMIN", "ORDER_SERVICE"})
  public RestResponse<ReservationResponse> releaseReservation(UUID orderId) {
    try (var ignored = MDC.putCloseable("orderId", orderId.toString())) {
      Reservation reservation = reservationUseCase.release(orderId);
      LOG.info("Released stock reservation: status={}", reservation.status());
      return RestResponse.ok(toResponse(reservation));
    }
  }

  @Override
  @RolesAllowed({"ADMIN", "ORDER_SERVICE"})
  public RestResponse<ReservationResponse> confirmReservation(UUID orderId) {
    try (var ignored = MDC.putCloseable("orderId", orderId.toString())) {
      Reservation reservation = reservationUseCase.confirm(orderId);
      LOG.info("Confirmed stock reservation: status={}", reservation.status());
      return RestResponse.ok(toResponse(reservation));
    }
  }

  private static Reservation.Line toLine(ReservationLine line) {
    if (line == null || line.getQuantity() == null) {
      throw new InventoryException(InventoryException.Reason.INVALID_REQUEST,
          "Each line requires a product ID and a positive quantity");
    }
    return new Reservation.Line(line.getProductId(), line.getQuantity());
  }

  private static StockResponse toResponse(Stock stock) {
    return new StockResponse(stock.productId(), stock.available(), stock.reserved());
  }

  private static ReservationResponse toResponse(Reservation reservation) {
    var lines = reservation.lines().stream()
        .map(line -> new ReservationLine(line.productId(), line.quantity()))
        .toList();
    return new ReservationResponse(reservation.orderId(),
        ReservationResponse.StatusEnum.valueOf(reservation.status().name()), lines);
  }
}
