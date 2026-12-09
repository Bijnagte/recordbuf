package io.github.bijnagte.petstore.serde;

import io.github.bijnagte.petstore.model.AdvanceOrderRequest;
import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.Cat;
import io.github.bijnagte.petstore.model.Dog;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderEvent;
import io.github.bijnagte.petstore.model.OrderStatusUpdate;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import io.micronaut.serde.annotation.SerdeImport;

/**
 * Opt-in {@code -Pserde} build only (see SERDE.md): gives Micronaut Serde introspection metadata
 * for the generated records, which carry no {@code @Serdeable} of their own.
 */
@SerdeImport(AdvanceOrderRequest.class)
@SerdeImport(Bird.class)
@SerdeImport(Cat.class)
@SerdeImport(Dog.class)
@SerdeImport(Order.class)
@SerdeImport(OrderEvent.class)
@SerdeImport(OrderStatusUpdate.class)
@SerdeImport(Pet.class)
@SerdeImport(PlaceOrderRequest.class)
final class SerdeConfig {
  private SerdeConfig() {}
}
