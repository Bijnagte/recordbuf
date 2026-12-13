package bijnagte.recordbuf.plugin.model;

import static bijnagte.recordbuf.plugin.core.ViewSchemas.field;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.flat;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.message;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.messageField;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.view;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.load;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.messageNamed;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.refOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import recordbuf.RecordbufOptions;

/**
 * U8 of the message view composition plan: an entity may be keyed by a flattened id view, whose
 * leaves must all be keyable scalars, and a ref may hold that id view (singular or repeated). The
 * single-field forms are covered, unchanged, by {@link EntityKeyOptionTest} and {@link
 * RelationOptionTest}.
 */
@SuppressWarnings("BadImport")
class IdViewRelationTest {

  // --- schema pieces ---

  private static DescriptorProto.Builder withEntity(
      DescriptorProto.Builder m, String key, boolean resolvable) {
    return m.setOptions(
        MessageOptions.newBuilder()
            .setExtension(
                RecordbufOptions.entity,
                recordbuf.EntityKey.newBuilder().setKey(key).setResolvable(resolvable).build()));
  }

  private static FieldDescriptorProto.Builder withRef(
      FieldDescriptorProto.Builder f, String type, String edge, @Nullable String key) {
    recordbuf.Ref.Builder ref = recordbuf.Ref.newBuilder().setType(type).setEdge(edge);
    if (key != null) {
      ref.setKey(key);
    }
    return f.setOptions(
        FieldOptions.newBuilder(f.getOptions()).setExtension(RecordbufOptions.ref, ref.build()));
  }

  private static FieldDescriptorProto.Builder repeated(FieldDescriptorProto.Builder f) {
    return f.setLabel(Label.LABEL_REPEATED);
  }

  private static DescriptorProto.Builder petId() {
    return view("PetId", field("id", 1, Type.TYPE_STRING));
  }

  /** {@code Pet}, an entity keyed by its flattened {@code PetId}. */
  private static DescriptorProto.Builder pet() {
    return withEntity(
        message("Pet", flat("pet_id", 1, "PetId", true), field("name", 2, Type.TYPE_STRING)),
        "pet_id",
        true);
  }

  private static FileDescriptorProto shop(DescriptorProto.Builder... messages) {
    FileDescriptorProto.Builder file =
        FileDescriptorProto.newBuilder()
            .setName("shop.proto")
            .setPackage("shop")
            .setSyntax("proto3");
    for (DescriptorProto.Builder m : messages) {
      file.addMessageType(m);
    }
    return file.build();
  }

  private static String failureOf(FileDescriptorProto file) {
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> load(file));
    return Objects.requireNonNull(e.getMessage(), "exception message should be set");
  }

  // --- entity keys (R22) ---

  @Test
  void anEntityMayBeKeyedByAFlattenedIdView() {
    Message loaded = messageNamed(load(shop(petId(), pet())), "Pet");

    assertEquals(new EntityKey("pet_id", true), loaded.entity());
  }

  @Test
  void aCompositeIdViewKeysAnEntityThroughEveryLeafTransitively() {
    DescriptorProto.Builder orderId = view("OrderId", field("order", 1, Type.TYPE_STRING));
    DescriptorProto.Builder lineId =
        view(
            "OrderLineId", flat("order_id", 1, "OrderId", true), field("line", 2, Type.TYPE_INT32));
    DescriptorProto.Builder line =
        withEntity(message("OrderLine", flat("line_id", 1, "OrderLineId", true)), "line_id", true);

    Message loaded = messageNamed(load(shop(orderId, lineId, line)), "OrderLine");

    assertEquals(new EntityKey("line_id", true), loaded.entity());
  }

  @Test
  void aNullableViewKeyFails() {
    DescriptorProto.Builder pet =
        withEntity(message("Pet", flat("pet_id", 1, "PetId", false)), "pet_id", true);

    String m = failureOf(shop(petId(), pet));

    assertTrue(m.contains("\"pet_id\"") && m.contains("nullable flattened id view"), m);
  }

  @Test
  void aKeyNamingANonFlattenedMessageFieldFails() {
    DescriptorProto.Builder pet =
        withEntity(message("Pet", messageField("pet_id", 1, "PetId")), "pet_id", true);

    String m = failureOf(shop(petId(), pet));

    assertTrue(m.contains("\"pet_id\"") && m.contains("singular scalar"), m);
    assertTrue(m.contains("flattened view"), m);
  }

  @Test
  void aViewKeyWithABytesLeafFails() {
    DescriptorProto.Builder petId = view("PetId", field("id", 1, Type.TYPE_BYTES));

    String m = failureOf(shop(petId, pet()));

    assertTrue(m.contains("shop.PetId.id") && m.contains("of type bytes"), m);
  }

  @Test
  void aViewKeyWithANonKeyableLeafDeepInItsTreeFails() {
    DescriptorProto.Builder orderId = view("OrderId", field("weight", 1, Type.TYPE_DOUBLE));
    DescriptorProto.Builder lineId =
        view(
            "OrderLineId", flat("order_id", 1, "OrderId", true), field("line", 2, Type.TYPE_INT32));
    DescriptorProto.Builder line =
        withEntity(message("OrderLine", flat("line_id", 1, "OrderLineId", true)), "line_id", true);

    String m = failureOf(shop(orderId, lineId, line));

    assertTrue(m.contains("shop.OrderId.weight") && m.contains("of type double"), m);
  }

  @Test
  void aViewKeyWithARepeatedOrMessageLeafFails() {
    DescriptorProto.Builder tagged =
        view(
            "PetId",
            field("id", 1, Type.TYPE_STRING),
            repeated(field("tags", 2, Type.TYPE_STRING)));

    String m = failureOf(shop(tagged, pet()));

    assertTrue(m.contains("shop.PetId.tags") && m.contains("singular scalar"), m);
  }

  @Test
  void aViewKeyWithAOneofLeafFails() {
    DescriptorProto.Builder petId =
        view("PetId", field("id", 1, Type.TYPE_STRING).setOneofIndex(0))
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("which"));

    String m = failureOf(shop(petId, pet()));

    assertTrue(m.contains("shop.PetId.id") && m.contains("oneof member"), m);
  }

  @Test
  void aStubEntityMayHoldJustItsIdView() {
    DescriptorProto.Builder customerId = view("CustomerId", field("id", 1, Type.TYPE_STRING));
    DescriptorProto.Builder customer =
        withEntity(
            message("Customer", flat("customer_id", 1, "CustomerId", true)), "customer_id", false);

    Message loaded = messageNamed(load(shop(customerId, customer)), "Customer");

    assertEquals(new EntityKey("customer_id", false), loaded.entity());
  }

  // --- refs (R23) ---

  @Test
  void singularAndRepeatedRefsMayHoldTheTargetsIdView() {
    DescriptorProto.Builder order =
        message(
            "Order",
            withRef(repeated(messageField("pet_ids", 1, "PetId")), "Pet", "pets", null),
            withRef(messageField("favorite_id", 2, "PetId"), "Pet", "favorite", null));

    Message loaded = messageNamed(load(shop(petId(), pet(), order)), "Order");

    Ref expected = Ref.builder().target("shop.Pet").edge("pets").key("pet_id").build();
    assertEquals(expected, refOf(loaded, "pet_ids"));
    assertEquals("pet_id", refOf(loaded, "favorite_id").key());
  }

  @Test
  void aRefOfAnotherIdViewFailsWithATypeMismatch() {
    DescriptorProto.Builder orderId = view("OrderId", field("id", 1, Type.TYPE_STRING));
    DescriptorProto.Builder order =
        message("Order", withRef(messageField("pet_id", 1, "OrderId"), "Pet", "pet", null));

    String m = failureOf(shop(petId(), orderId, pet(), order));

    assertTrue(m.contains("shop.OrderId") && m.contains("shop.PetId"), m);
    assertTrue(m.contains("same id view"), m);
  }

  @Test
  void aMessageRefToAScalarKeyFails() {
    DescriptorProto.Builder plainPet = message("Pet", field("id", 1, Type.TYPE_STRING));
    DescriptorProto.Builder order =
        message("Order", withRef(messageField("pet_id", 1, "PetId"), "Pet", "pet", null));

    String m = failureOf(shop(petId(), plainPet, order));

    assertTrue(m.contains("shop.PetId") && m.contains("scalar"), m);
  }

  @Test
  void aScalarRefToAnIdViewKeyFails() {
    DescriptorProto.Builder order =
        message("Order", withRef(field("pet_id", 1, Type.TYPE_STRING), "Pet", "pet", null));

    String m = failureOf(shop(petId(), pet(), order));

    assertTrue(m.contains("java.lang.String") && m.contains("shop.PetId"), m);
  }

  @Test
  void aRefOnAFlattenedFieldFails() {
    DescriptorProto.Builder order =
        message("Order", withRef(flat("pet_id", 1, "PetId", true), "Pet", "pet", null));

    String m = failureOf(shop(petId(), pet(), order));

    assertTrue(m.contains("\"pet_id\"") && m.contains("flattened"), m);
  }
}
