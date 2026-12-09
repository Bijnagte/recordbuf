package io.github.bijnagte.petstore.scenarios;

/**
 * How a scenario creates the data it needs before its subject runs. A target names the transport
 * that does it: a scenario about a GraphQL query or subscription does not care whether its pets and
 * orders came in through GraphQL mutations or REST, and a framework that cannot serve the mutations
 * can still run it. A scenario whose subject <em>is</em> a mutation sends that mutation itself and
 * uses the fixtures only for the rest of its data.
 *
 * <p>Implementations: {@code GraphQlFixtures} (the mutations) and {@code RestFixtures}. Each is
 * built from the HTTP base address and fails the calling test when a call does not succeed.
 */
public interface PetStoreFixtures {

  /**
   * Creates a parrot.
   *
   * @param name the pet's name
   * @return the new pet's id
   */
  String createPet(String name);

  /**
   * Deletes a pet.
   *
   * @param petId the pet's id
   */
  void deletePet(String petId);

  /**
   * Places an order for pets.
   *
   * @param petIds the ids of the pets to order
   * @return the new order's id
   */
  String placeOrder(String... petIds);

  /**
   * Moves an order to a status.
   *
   * @param orderId the order's id
   * @param status the proto enum name of the new status, such as {@code ORDER_STATUS_PACKED}
   */
  void advanceOrder(String orderId, String status);

  /**
   * Creates a parrot and an order for it.
   *
   * @param petName the pet's name
   * @return the new order's id
   */
  default String newOrder(String petName) {
    return placeOrder(createPet(petName));
  }
}
