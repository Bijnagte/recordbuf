package bijnagte.recordbuf.plugin.model;

import static bijnagte.recordbuf.plugin.model.RelationDescriptors.field;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.fieldNamed;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.file;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.load;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.messageNamed;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.refOf;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.repeatedStringField;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withEntity;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withJavaType;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withJsonIgnored;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withJsonName;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withRef;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumValueDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/**
 * U1 of the GraphQL bridge plan: the {@code recordbuf.ref} option (tag 50016) is read into {@link
 * Field#ref()}, resolved against the request's {@link FileTable} by {@link Relations}, and every
 * way a relationship can be wrong fails generation, on a GraphQL-off file too.
 */
@SuppressWarnings("BadImport")
class RelationOptionTest {

  private static final String UUID = "java.util.UUID";

  /** {@code Pet} whose {@code id} is a UUID format field. */
  private static DescriptorProto.Builder petWithUuidId() {
    return message("Pet", withJavaType(stringField("id", 1), UUID), stringField("name", 2));
  }

  private static String failureOf(FileDescriptorProto file, FileDescriptorProto... others) {
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> load(file, others));
    return Objects.requireNonNull(e.getMessage(), "exception message should be set");
  }

  // --- resolution ---

  @Test
  void repeatedUuidIdsResolveToTargetEdgeAndIdKey() {
    DescriptorProto.Builder order =
        message(
            "Order",
            withRef(withJavaType(repeatedStringField("pet_ids", 1), UUID), "Pet", "pets", null));
    ProtoFile loaded = load(file("shop.proto", null, petWithUuidId(), order));

    Ref ref = refOf(messageNamed(loaded, "Order"), "pet_ids");

    assertEquals(new Ref("shop.Pet", "pets", "id"), ref);
    assertNull(fieldNamed(messageNamed(loaded, "Pet"), "id").ref());
  }

  @Test
  void targetEntityKeyIsTheDefaultKey() {
    DescriptorProto.Builder sku =
        withEntity(message("Product", stringField("sku", 1), stringField("id", 2)), "sku", null);
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("product", 1), "Product", "item", null));

    Ref ref = refOf(messageNamed(load(file("shop.proto", null, sku, order)), "Order"), "product");

    assertEquals("sku", ref.key());
  }

  @Test
  void explicitKeyWinsOverEntityKeyAndId() {
    DescriptorProto.Builder product =
        withEntity(
            message("Product", stringField("sku", 1), stringField("code", 2), stringField("id", 3)),
            "sku",
            null);
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("product", 1), "Product", "item", "code"));

    Ref ref =
        refOf(messageNamed(load(file("shop.proto", null, product, order)), "Order"), "product");

    assertEquals("code", ref.key());
  }

  @Test
  void explicitKeyResolvesWhenTargetHasNoEntityKeyAndNoId() {
    DescriptorProto.Builder product = message("Product", stringField("code", 1));
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("product", 1), "Product", "item", "code"));

    Ref ref =
        refOf(messageNamed(load(file("shop.proto", null, product, order)), "Order"), "product");

    assertEquals(new Ref("shop.Product", "item", "code"), ref);
  }

  @Test
  void leadingDotAndPackageQualifiedTypeNamesResolve() {
    DescriptorProto.Builder pet = message("Pet", stringField("id", 1));
    DescriptorProto.Builder order =
        message(
            "Order",
            withRef(stringField("a", 1), ".shop.Pet", "petA", null),
            withRef(stringField("b", 2), "shop.Pet", "petB", null));

    Message loaded = messageNamed(load(file("shop.proto", null, pet, order)), "Order");

    assertEquals("shop.Pet", refOf(loaded, "a").target());
    assertEquals("shop.Pet", refOf(loaded, "b").target());
  }

  @Test
  void targetMayLiveInAnotherFileOfTheRequest() {
    FileDescriptorProto pets = file("pets.proto", null, message("Pet", stringField("id", 1)));
    FileDescriptorProto orders =
        file(
            "orders.proto",
            null,
            message("Order", withRef(stringField("pet", 1), "Pet", "petRef", null)));

    ProtoFile loaded = load(orders, pets);

    assertEquals("shop.Pet", refOf(messageNamed(loaded, "Order"), "pet").target());
  }

  @Test
  void edgeMayReuseTheJsonNameOfAJsonIgnoredField() {
    DescriptorProto.Builder order =
        message(
            "Order",
            withRef(stringField("pet", 1), "Pet", "petRef", null),
            withJsonIgnored(stringField("pet_ref", 2)));

    Message loaded =
        messageNamed(
            load(file("shop.proto", null, message("Pet", stringField("id", 1)), order)), "Order");

    assertEquals("petRef", refOf(loaded, "pet").edge());
  }

  // --- failures ---

  @Test
  void missingTargetNamesFieldAndType() {
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("pet_id", 1), "Nope", "pet", null));

    String m = failureOf(file("shop.proto", null, order));

    assertTrue(m.contains("pet_id") && m.contains("Nope"), m);
  }

  @Test
  void enumTargetIsNotAMessage() {
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("kind", 1), "Kind", "kindRef", null));
    FileDescriptorProto withEnum =
        file("shop.proto", null, order).toBuilder()
            .addEnumType(
                EnumDescriptorProto.newBuilder()
                    .setName("Kind")
                    .addValue(EnumValueDescriptorProto.newBuilder().setName("A").setNumber(0)))
            .build();

    String m = failureOf(withEnum);

    assertTrue(m.contains("kind") && m.contains("Kind"), m);
  }

  @Test
  void explicitKeyThatDoesNotExistFails() {
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("pet_id", 1), "Pet", "pet", "missing"));

    String m = failureOf(file("shop.proto", null, petWithUuidId(), order));

    assertTrue(m.contains("pet_id") && m.contains("missing"), m);
  }

  @Test
  void defaultIdKeyMissingFails() {
    DescriptorProto.Builder pet = message("Pet", stringField("name", 1));
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("pet_id", 1), "Pet", "pet", null));

    String m = failureOf(file("shop.proto", null, pet, order));

    assertTrue(m.contains("\"id\""), m);
  }

  @Test
  void keyThatIsNotASingularScalarFails() {
    DescriptorProto.Builder pet = message("Pet", repeatedStringField("tags", 1));
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("pet_id", 1), "Pet", "pet", "tags"));

    String m = failureOf(file("shop.proto", null, pet, order));

    assertTrue(m.contains("tags") && m.contains("singular scalar"), m);
  }

  @Test
  void messageTypedKeyFails() {
    DescriptorProto.Builder pet =
        message(
            "Pet",
            field("owner", 1, Type.TYPE_MESSAGE, Label.LABEL_OPTIONAL).setTypeName(".shop.Pet"));
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("pet_id", 1), "Pet", "pet", "owner"));

    String m = failureOf(file("shop.proto", null, pet, order));

    assertTrue(m.contains("owner") && m.contains("singular scalar"), m);
  }

  @Test
  void idFieldTypeMustMatchKeyTypeAfterJavaType() {
    DescriptorProto.Builder order =
        message("Order", withRef(repeatedStringField("pet_ids", 1), "Pet", "pets", null));

    String m = failureOf(file("shop.proto", null, petWithUuidId(), order));

    assertTrue(m.contains("java.lang.String") && m.contains(UUID), m);
  }

  @Test
  void idFieldMustBeAScalar() {
    DescriptorProto.Builder order =
        message(
            "Order",
            withRef(
                field("pet", 1, Type.TYPE_MESSAGE, Label.LABEL_OPTIONAL).setTypeName(".shop.Pet"),
                "Pet",
                "petRef",
                null));

    String m = failureOf(file("shop.proto", null, petWithUuidId(), order));

    assertTrue(m.contains("pet") && m.contains("scalar"), m);
  }

  @Test
  void refOnOneofMemberFails() {
    DescriptorProto.Builder order =
        message(
                "Order",
                withRef(withJavaType(stringField("pet_id", 1), UUID), "Pet", "pet", null)
                    .setOneofIndex(0))
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("target"));

    String m = failureOf(file("shop.proto", null, petWithUuidId(), order));

    assertTrue(m.contains("pet_id") && m.contains("oneof"), m);
  }

  @Test
  void refKeyThatIsAOneofMemberFails() {
    DescriptorProto.Builder pet =
        message("Pet", stringField("id", 1), stringField("sku", 2).setOneofIndex(0))
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("which"));
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("pet_sku", 1), "Pet", "pet", "sku"));

    String m = failureOf(file("shop.proto", null, pet, order));

    assertTrue(m.contains("\"sku\"") && m.contains("Pet") && m.contains("oneof member"), m);
  }

  @Test
  void refKeyThatIsJsonIgnoredFails() {
    DescriptorProto.Builder pet =
        message("Pet", stringField("id", 1), withJsonIgnored(stringField("sku", 2)));
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("pet_sku", 1), "Pet", "pet", "sku"));

    String m = failureOf(file("shop.proto", null, pet, order));

    assertTrue(m.contains("\"sku\"") && m.contains("Pet") && m.contains("json_ignored"), m);
  }

  @Test
  void defaultIdKeyThatIsJsonIgnoredFails() {
    DescriptorProto.Builder pet = message("Pet", withJsonIgnored(stringField("id", 1)));
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("pet_id", 1), "Pet", "pet", null));

    assertTrue(failureOf(file("shop.proto", null, pet, order)).contains("json_ignored"));
  }

  @Test
  void refOnMapFieldFails() {
    DescriptorProto.Builder order =
        message(
                "Order",
                withRef(
                    field("pets", 1, Type.TYPE_MESSAGE, Label.LABEL_REPEATED)
                        .setTypeName(".shop.Order.PetsEntry"),
                    "Pet",
                    "petRef",
                    null))
            .addNestedType(
                DescriptorProto.newBuilder()
                    .setName("PetsEntry")
                    .setOptions(MessageOptions.newBuilder().setMapEntry(true))
                    .addField(stringField("key", 1))
                    .addField(stringField("value", 2)));

    String m = failureOf(file("shop.proto", null, petWithUuidId(), order));

    assertTrue(m.contains("pets") && m.contains("map"), m);
  }

  @Test
  void edgeNameCollidingWithAJsonNameFails() {
    DescriptorProto.Builder order =
        message(
            "Order", withRef(withJavaType(stringField("pet_id", 1), UUID), "Pet", "petId", null));

    String m = failureOf(file("shop.proto", null, petWithUuidId(), order));

    assertTrue(m.contains("petId") && m.contains("pet_id"), m);
  }

  @Test
  void edgeNameCollidingWithAJsonNameOverrideFails() {
    DescriptorProto.Builder order =
        message(
            "Order",
            withRef(withJavaType(stringField("pet_id", 1), UUID), "Pet", "pets", null),
            withJsonName(stringField("label", 2), "pets"));

    String m = failureOf(file("shop.proto", null, petWithUuidId(), order));

    assertTrue(m.contains("pets") && m.contains("label"), m);
  }

  @Test
  void twoRefsDeclaringTheSameEdgeFail() {
    DescriptorProto.Builder pet = message("Pet", stringField("id", 1));
    DescriptorProto.Builder order =
        message(
            "Order",
            withRef(stringField("a", 1), "Pet", "pet", null),
            withRef(stringField("b", 2), "Pet", "pet", null));

    String m = failureOf(file("shop.proto", null, pet, order));

    assertTrue(m.contains("pet") && m.contains("\"a\"") && m.contains("\"b\""), m);
  }

  @Test
  void badRefStillFailsOnAGraphQlOffFile() {
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("pet_id", 1), "Nope", "pet", null));

    String m = failureOf(file("shop.proto", false, order));

    assertTrue(m.contains("Nope"), m);
  }

  @Test
  void validRefLoadsOnAGraphQlOffFile() {
    DescriptorProto.Builder order =
        message("Order", withRef(withJavaType(stringField("pet_id", 1), UUID), "Pet", "pet", null));

    ProtoFile loaded = load(file("shop.proto", false, petWithUuidId(), order));

    assertEquals("pet", refOf(messageNamed(loaded, "Order"), "pet_id").edge());
    assertEquals(false, loaded.featureOption(Feature.GRAPHQL));
  }
}
