package bijnagte.recordbuf.plugin.model;

import static bijnagte.recordbuf.plugin.model.RelationDescriptors.field;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.file;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.load;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.messageNamed;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.repeatedStringField;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withEntity;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withJavaType;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/**
 * U1 of the GraphQL bridge plan: the {@code recordbuf.entity} option (tag 50015) is read into
 * {@link Message#entity()} and validated: the key is a singular scalar or format field, and a
 * non-resolvable entity (a stub for another subgraph's entity) holds only its key field.
 */
@SuppressWarnings("BadImport")
class EntityKeyOptionTest {

  private static String failureOf(FileDescriptorProto file) {
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> load(file));
    return Objects.requireNonNull(e.getMessage(), "exception message should be set");
  }

  @Test
  void entityKeyIsReadAndResolvableDefaultsToTrue() {
    DescriptorProto.Builder pet =
        withEntity(message("Pet", stringField("id", 1), stringField("name", 2)), "id", null);

    Message loaded = messageNamed(load(file("shop.proto", null, pet)), "Pet");

    assertEquals(new EntityKey("id", true), loaded.entity());
  }

  @Test
  void messageWithoutTheOptionHasNoEntity() {
    Message loaded =
        messageNamed(load(file("shop.proto", null, message("Pet", stringField("id", 1)))), "Pet");

    assertNull(loaded.entity());
  }

  @Test
  void formatFieldIsAValidKey() {
    DescriptorProto.Builder pet =
        withEntity(
            message("Pet", withJavaType(stringField("id", 1), "java.util.UUID")), "id", true);

    assertEquals(
        new EntityKey("id", true),
        messageNamed(load(file("shop.proto", null, pet)), "Pet").entity());
  }

  @Test
  void nonResolvableStubHoldingOnlyItsKeyLoads() {
    DescriptorProto.Builder customer =
        withEntity(message("Customer", stringField("id", 1)), "id", false);

    Message loaded = messageNamed(load(file("shop.proto", null, customer)), "Customer");

    assertEquals(new EntityKey("id", false), loaded.entity());
  }

  @Test
  void repeatedKeyFails() {
    DescriptorProto.Builder pet =
        withEntity(message("Pet", repeatedStringField("tags", 1)), "tags", null);

    String m = failureOf(file("shop.proto", null, pet));

    assertTrue(m.contains("tags") && m.contains("singular scalar"), m);
  }

  @Test
  void messageTypedKeyFails() {
    DescriptorProto.Builder pet =
        withEntity(
            message(
                "Pet",
                field("owner", 1, Type.TYPE_MESSAGE, Label.LABEL_OPTIONAL)
                    .setTypeName(".shop.Pet")),
            "owner",
            null);

    String m = failureOf(file("shop.proto", null, pet));

    assertTrue(m.contains("owner") && m.contains("singular scalar"), m);
  }

  @Test
  void keyThatIsAOneofMemberFails() {
    DescriptorProto.Builder pet =
        withEntity(
            message("Pet", stringField("id", 1).setOneofIndex(0))
                .addOneofDecl(OneofDescriptorProto.newBuilder().setName("which")),
            "id",
            null);

    String m = failureOf(file("shop.proto", null, pet));

    assertTrue(m.contains("\"id\"") && m.contains("oneof member"), m);
  }

  @Test
  void keyThatIsAProto3OptionalFieldIsStillAKey() {
    DescriptorProto.Builder pet =
        withEntity(
            message("Pet", stringField("id", 1).setOneofIndex(0).setProto3Optional(true))
                .addOneofDecl(OneofDescriptorProto.newBuilder().setName("_id")),
            "id",
            null);

    assertEquals(
        new EntityKey("id", true),
        messageNamed(load(file("shop.proto", null, pet)), "Pet").entity());
  }

  @Test
  void bytesFloatAndDoubleKeysFail() {
    for (Type type : List.of(Type.TYPE_BYTES, Type.TYPE_FLOAT, Type.TYPE_DOUBLE)) {
      DescriptorProto.Builder pet =
          withEntity(message("Pet", field("id", 1, type, Label.LABEL_OPTIONAL)), "id", null);

      String m = failureOf(file("shop.proto", null, pet));

      String typeName = type.name().substring("TYPE_".length()).toLowerCase(Locale.ROOT);
      assertTrue(m.contains("\"id\"") && m.contains("of type " + typeName), m);
    }
  }

  @Test
  void integerAndBoolKeysLoad() {
    for (Type type : List.of(Type.TYPE_INT32, Type.TYPE_INT64, Type.TYPE_UINT64, Type.TYPE_BOOL)) {
      DescriptorProto.Builder pet =
          withEntity(message("Pet", field("id", 1, type, Label.LABEL_OPTIONAL)), "id", null);

      assertEquals(
          new EntityKey("id", true),
          messageNamed(load(file("shop.proto", null, pet)), "Pet").entity());
    }
  }

  @Test
  void keyNamingAMissingFieldFails() {
    DescriptorProto.Builder pet = withEntity(message("Pet", stringField("id", 1)), "sku", null);

    String m = failureOf(file("shop.proto", null, pet));

    assertTrue(m.contains("Pet") && m.contains("sku"), m);
  }

  @Test
  void emptyKeyFails() {
    DescriptorProto.Builder pet = withEntity(message("Pet", stringField("id", 1)), "", null);

    String m = failureOf(file("shop.proto", null, pet));

    assertTrue(m.contains("Pet") && m.contains("empty key"), m);
  }

  @Test
  void nonResolvableEntityWithASecondFieldFails() {
    DescriptorProto.Builder customer =
        withEntity(message("Customer", stringField("id", 1), stringField("name", 2)), "id", false);

    String m = failureOf(file("shop.proto", null, customer));

    assertTrue(m.contains("Customer") && m.contains("only its key field"), m);
  }

  @Test
  void invalidEntityStillFailsOnAGraphQlOffFile() {
    DescriptorProto.Builder pet = withEntity(message("Pet", stringField("id", 1)), "sku", null);

    String m = failureOf(file("shop.proto", false, pet));

    assertTrue(m.contains("sku"), m);
  }
}
