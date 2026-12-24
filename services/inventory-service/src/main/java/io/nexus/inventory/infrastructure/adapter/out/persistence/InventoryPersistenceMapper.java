package io.nexus.inventory.infrastructure.adapter.out.persistence;

import io.nexus.inventory.domain.model.Reservation;
import io.nexus.inventory.domain.model.Stock;

final class InventoryPersistenceMapper {

  private InventoryPersistenceMapper() {}

  static Stock toDomain(StockEntity entity) {
    return new Stock(entity.productId, entity.available, entity.reserved);
  }

  static Reservation toDomain(ReservationEntity entity) {
    var lines = entity.lines.stream()
        .map(line -> new Reservation.Line(line.productId(), line.quantity()))
        .toList();
    return new Reservation(entity.orderId, Reservation.Status.valueOf(entity.status), lines);
  }

  static ReservationEntity.Line toEntityLine(Reservation.Line line) {
    return new ReservationEntity.Line(line.productId(), line.quantity());
  }
}
