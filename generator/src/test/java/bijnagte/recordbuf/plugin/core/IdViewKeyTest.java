package bijnagte.recordbuf.plugin.core;

import static bijnagte.recordbuf.plugin.core.ViewSchemas.IDS;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.compileAndRun;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.entity;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.field;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.flat;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.generate;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.ids;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.message;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.view;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.CodeGenerator;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/**
 * U9 of the message view composition plan: every id view's record gets {@code toKey()}, which drops
 * the carriers so a decoded id equals the key a batch loader maps (KTD9). A view that keys nothing
 * gets none.
 */
@SuppressWarnings("BadImport")
class IdViewKeyTest {

  private static final String DRIVER =
"""
      package e2e;

      import java.util.LinkedHashMap;
      import java.util.Map;
import java.util.Objects;
      import shop.OrderId;
      import shop.OrderLineId;
      import shop.PetId;
      import tools.jackson.databind.json.JsonMapper;

      public final class Driver {
        // field 1 "p1", then an unknown varint field 9 = 1
        private static final byte[] PET_ID = {0x0A, 0x02, 'p', '1', 0x48, 0x01};
        // field 1 { field 1 "o1", unknown field 9 = 1 }, field 2 = 3
        private static final byte[] LINE_ID = {0x0A, 0x06, 0x0A, 0x02, 'o', '1', 0x48, 0x01, 0x10, 0x03};

        public static Map<String, Object> run() throws Exception {
          PetId clean = PetId.builder().id("p1").build();
          PetId decoded = PetId.fromBytes(PET_ID);
          PetId fromJson = new JsonMapper().readValue("{\\"id\\":\\"p1\\",\\"x\\":1}", PetId.class);
          OrderLineId cleanLine =
              OrderLineId.builder().orderId(OrderId.builder().order("o1").build()).line(3).build();
          OrderLineId decodedLine = OrderLineId.fromBytes(LINE_ID);
          OrderLineId noOrder = OrderLineId.builder().line(4).build();

          Map<String, Object> out = new LinkedHashMap<>();
          out.put("cleanIsItsOwnKey", clean.toKey() == clean);
          out.put("decodedDiffers", !decoded.equals(clean));
          out.put("decodedKeyEqualsClean", decoded.toKey().equals(clean));
          out.put("decodedKeyHasNoUnknownFields", decoded.toKey().unknownFields().isEmpty());
          out.put("jsonDiffers", !fromJson.equals(clean));
          out.put("jsonKeyEqualsClean", fromJson.toKey().equals(clean));
          out.put("lineDiffers", !decodedLine.equals(cleanLine));
          out.put("lineKeyEqualsClean", decodedLine.toKey().equals(cleanLine));
          out.put("cleanLineIsItsOwnKey", cleanLine.toKey() == cleanLine);
          out.put("noOrderIsItsOwnKey", noOrder.toKey() == noOrder);
          return out;
        }
      }
""";

  private static Map<String, String> generateIds() {
    return generate("avro=off", List.of(ids()), IDS);
  }

  private static String sourceOf(Map<String, String> sources, String simpleName) {
    return Objects.requireNonNull(
        sources.get("shop/" + simpleName + ".java"),
        simpleName + " was not generated: " + sources.keySet());
  }

  @Test
  void everyViewGetsToKeyAndNoOtherMessageDoes() {
    Map<String, String> sources = generateIds();

    for (String view :
        List.of("PetId", "PetData", "AnimalId", "OrderLineId", "OrderId", "KeeperId")) {
      assertTrue(
          sourceOf(sources, view).contains("public " + view + " toKey()"),
          view + " has no toKey()");
    }
    for (String other : List.of("Pet", "Animal", "OrderLine", "Keeper", "Visit")) {
      assertFalse(sourceOf(sources, other).contains("toKey()"), other + " has a toKey()");
    }
  }

  @Test
  void toKeyNormalizesTheCarriersOfTheViewAndOfTheViewsItFlattens() throws Exception {
    Map<?, ?> out = compileAndRun(generateIds(), DRIVER);

    for (Map.Entry<?, ?> entry : out.entrySet()) {
      assertEquals(true, entry.getValue(), String.valueOf(entry.getKey()));
    }
  }

  @Test
  void anIdViewWithAToKeyAccessorFails() {
    FileDescriptorProto file =
        FileDescriptorProto.newBuilder()
            .setName(IDS)
            .setPackage("shop")
            .setSyntax("proto3")
            .addMessageType(
                view(
                    "PetId",
                    field("id", 1, Type.TYPE_STRING),
                    field("to_key", 2, Type.TYPE_STRING)))
            .addMessageType(
                entity(message("Pet", flat("pet_id", 1, "PetId", true)), "pet_id", true))
            .build();

    CodeGeneratorRequest request =
        CodeGeneratorRequest.newBuilder()
            .addProtoFile(file)
            .addFileToGenerate(IDS)
            .setParameter("avro=off")
            .build();

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> new CodeGenerator().generate(request));

    String message = String.valueOf(e.getMessage());
    assertTrue(
        message.contains("\"toKey\"") && message.contains("the toKey() of id view shop.PetId"),
        message);
  }
}
