package io.nexus.catalog.application.model;

import io.nexus.catalog.domain.model.Product;
import java.util.List;

public record ProductPage(List<Product> products, long totalRecords, boolean hasNext) {

  public ProductPage {
    products = List.copyOf(products);
  }
}
