package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.model.Cat;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * The REST surface: CRUD with the records as JSON, the {@code Invalid request} problem body, and
 * {@code AdvanceOrder} as {@code POST /orders/{id}/status}. Every scenario creates its own data. A
 * client sends a pet's {@code PetData} and gets back the {@code Pet}: the same flat JSON object
 * with the server's {@code id} and {@code addedAt}.
 */
public abstract class RestScenarios {

  /**
   * The app under test.
   *
   * @return the target
   */
  protected abstract PetStoreTarget target();

  private HttpCalls http() {
    return new HttpCalls(target());
  }

  private Pet createCat() {
    PetData cat =
        PetData.builder()
            .name("Felix")
            .kind(Cat.builder().breed("Siamese").indoor(true).build())
            .build();
    HttpCalls.Reply reply = http().post("/pets", ScenarioJson.write(cat));
    assertEquals(201, reply.status(), reply.body());
    return reply.as(Pet.class);
  }

  private Order placeOrder(Pet pet) {
    HttpCalls.Reply reply =
        http()
            .post(
                "/orders",
                ScenarioJson.write(
                    PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build()));
    assertEquals(201, reply.status(), reply.body());
    return reply.as(Order.class);
  }

  @Test
  void createdPetComesBackAsJsonWithDiscriminatorAndIsoTimestamp() {
    Pet created = createCat();

    assertNotNull(created.id());
    assertNotNull(created.addedAt());
    HttpCalls.Reply reply = http().get("/pets/" + created.id());
    assertEquals(200, reply.status(), reply.body());
    assertTrue(reply.body().contains("\"cat\""), reply.body());
    assertTrue(reply.body().contains("\"addedAt\":\"20"), reply.body());
    assertEquals(created, reply.as(Pet.class));
  }

  @Test
  void listUpdateAndDelete() {
    Pet created = createCat();

    List<Pet> pets = http().get("/pets").asList(Pet.class);
    assertTrue(pets.stream().anyMatch(p -> p.id().equals(created.id())));

    HttpCalls.Reply updated =
        http()
            .put(
                "/pets/" + created.id(),
                ScenarioJson.write(created.toPetData().toBuilder().name("Garfield").build()));
    assertEquals(200, updated.status(), updated.body());
    Pet garfield = updated.as(Pet.class);
    assertEquals("Garfield", garfield.name());
    assertEquals(created.id(), garfield.id());
    assertEquals(created.addedAt(), garfield.addedAt());
    assertNotNull(garfield.updatedAt());

    HttpCalls.Reply deleted = http().delete("/pets/" + created.id());
    assertEquals(204, deleted.status(), deleted.body());
    assertEquals("", deleted.body());
    assertEquals(404, http().get("/pets/" + created.id()).status());
  }

  @Test
  void malformedBodyIsABadRequest() {
    assertEquals(400, http().post("/pets", "{not json").status());
  }

  @Test
  void blankNameIsRejectedWithItsFieldName() {
    assertViolationOn(
        http().post("/pets", ScenarioJson.write(PetData.builder().name(" ").build())), "name");
  }

  @Test
  void negativePriceIsRejectedWithItsFieldName() {
    assertViolationOn(
        http()
            .post(
                "/pets",
                ScenarioJson.write(PetData.builder().name("Cheap").priceCents(-1).build())),
        "priceCents");
  }

  /** The record's decode, not a Validator, reports a value that is not a number. */
  @Test
  void unparseableValueIsRejectedWithItsFieldName() {
    assertViolationOn(
        http().post("/pets", "{\"name\":\"x\",\"priceCents\":\"abc\"}"), "priceCents");
  }

  @Test
  void orderWithoutPetsIsRejected() {
    assertViolationOn(
        http()
            .post(
                "/orders",
                ScenarioJson.write(PlaceOrderRequest.builder().petIds(List.of()).build())),
        "petIds");
  }

  /**
   * Pet ids are UUIDs in the record, so a string that is not one is rejected by the decode, which
   * names the id inside the list.
   */
  @Test
  void orderWithAPetIdThatIsNotAUuidIsRejectedWithItsFieldName() {
    assertViolationOn(http().post("/orders", "{\"petIds\":[{\"id\":\"nope\"}]}"), "petIds[0].id");
  }

  /**
   * The body is just the {@code OrderStatusChange}, with no id: the order is the one the path
   * names, and a later {@code GET} of that id sees the new status.
   */
  @Test
  void advancingAnOrderReturnsItWithTheNewStatus() {
    Order order = placeOrder(createCat());

    HttpCalls.Reply reply =
        http()
            .post(
                "/orders/" + order.id() + "/status",
                RestFixtures.advanceBody("ORDER_STATUS_SHIPPED"));
    assertEquals(200, reply.status(), reply.body());
    Order advanced = reply.as(Order.class);

    assertEquals(OrderStatus.ORDER_STATUS_SHIPPED, advanced.status());
    assertEquals(order.toBuilder().status(OrderStatus.ORDER_STATUS_SHIPPED).build(), advanced);
    assertEquals(advanced, http().get("/orders/" + order.id()).as(Order.class));
  }

  @Test
  void advancingAnUnknownOrderIsNotFound() {
    String unknown = UUID.randomUUID().toString();
    assertEquals(
        404,
        http()
            .post(
                "/orders/" + unknown + "/status", RestFixtures.advanceBody("ORDER_STATUS_SHIPPED"))
            .status());
  }

  /**
   * An order's own id is flat in its JSON, but each pet id is a {@code PetId}, so the list holds
   * one object per pet. In the record and on the wire too, each is a {@code PetId}.
   */
  @Test
  void orderPetIdsAreIdObjectsInJson() {
    Pet pet = createCat();

    HttpCalls.Reply reply = http().post("/orders", "{\"petIds\":[{\"id\":\"" + pet.id() + "\"}]}");

    assertEquals(201, reply.status(), reply.body());
    assertTrue(reply.body().contains("\"petIds\":[{\"id\":\"" + pet.id() + "\"}]"), reply.body());
    Order order = reply.as(Order.class);
    assertTrue(reply.body().contains("\"id\":\"" + order.id() + "\""), reply.body());
    assertEquals(List.of(pet.toPetId()), order.petIds());
  }

  @Test
  void unknownJsonPropertiesAreAcceptedAndKept() {
    PetData data = ScenarioJson.read("{\"name\":\"Odd\",\"mystery\":42}", PetData.class);
    assertEquals("Odd", data.name());
    assertEquals(42, data.jsonExtras().get("mystery").asInt());

    HttpCalls.Reply created = http().post("/pets", "{\"name\":\"Odd\",\"mystery\":42}");
    assertEquals(201, created.status(), created.body());
    Pet stored = http().get("/pets/" + created.as(Pet.class).id()).as(Pet.class);
    assertEquals("Odd", stored.name());
    assertEquals(42, stored.jsonExtras().get("mystery").asInt());
  }

  /**
   * Asserts the one error shape: a 400 {@code application/problem+json} "Invalid request" whose
   * violations name the field.
   */
  private static void assertViolationOn(HttpCalls.Reply bad, String field) {
    assertEquals(400, bad.status(), bad.body());
    String contentType = bad.header("Content-Type");
    assertNotNull(contentType, "Content-Type of " + bad.body());
    assertTrue(contentType.startsWith("application/problem+json"), contentType);
    JsonNode problem = bad.json();
    assertEquals(400, problem.get("status").asInt(), problem.toString());
    assertEquals("Invalid request", problem.get("title").asString());
    List<String> fields = new ArrayList<>();
    problem.get("violations").forEach(v -> fields.add(v.get("field").asString()));
    assertTrue(fields.contains(field), problem.toString());
  }
}
