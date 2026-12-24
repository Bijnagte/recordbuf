package bijnagte.recordbuf.plugin.core;

import static bijnagte.recordbuf.plugin.core.ViewSchemas.field;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.flat;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.message;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.messageField;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.view;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.withOneof;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A field the schema deprecates is {@code @Deprecated} wherever Java code can read or set it, so a
 * caller gets a warning. The generated code, which has to use the field, gets none.
 */
@SuppressWarnings("BadImport")
class DeprecationTest {

  private static final String TYPES = "types.proto";

  private static FieldDescriptorProto.Builder deprecated(FieldDescriptorProto.Builder f) {
    return f.setOptions(f.getOptions().toBuilder().setDeprecated(true));
  }

  private static FileDescriptorProto.Builder file(String name) {
    return FileDescriptorProto.newBuilder().setName(name).setPackage("shop").setSyntax("proto3");
  }

  /** A deprecated message in a file of its own, so its users import the deprecation. */
  private static FileDescriptorProto types() {
    DescriptorProto.Builder old = message("Old", field("text", 1, Type.TYPE_STRING));
    old.getOptionsBuilder().setDeprecated(true);
    return file(TYPES).addMessageType(old).build();
  }

  private static FileDescriptorProto shop() {
    return file(ViewSchemas.SHOP)
        .addDependency(TYPES)
        .addMessageType(
            view(
                "Meta",
                deprecated(field("sku", 1, Type.TYPE_STRING)),
                field("code", 2, Type.TYPE_STRING)))
        .addMessageType(
            withOneof(
                message(
                    "Item",
                    flat("meta", 1, "Meta", true),
                    deprecated(field("size", 2, Type.TYPE_INT32)),
                    field("name", 3, Type.TYPE_STRING),
                    messageField("legacy", 4, "Old")),
                "kind",
                deprecated(field("gone", 5, Type.TYPE_STRING)),
                field("kept", 6, Type.TYPE_STRING)))
        .build();
  }

  @Test
  void callersAreWarnedAndTheGeneratedCodeIsNot() throws Exception {
    Map<String, String> sources =
        ViewSchemas.generate(
            "graphql=on,avro=off", List.of(types(), shop()), TYPES, ViewSchemas.SHOP);

    // Compiles every generated file with -Xlint:all, and fails on any warning. The fixtures compile
    // the Avro wrappers with deprecation warnings as errors.
    Map<?, ?> deprecated =
        ViewSchemas.compileAndRun(
            sources,
            """
            package e2e;

            import java.lang.reflect.AnnotatedElement;
            import java.util.Map;
            import java.util.TreeMap;
            import shop.Item;
            import shop.MetaView;

            public class Driver {
              public static Map<String, Boolean> run() throws Exception {
                Map<String, Boolean> out = new TreeMap<>();
                put(out, "size()", Item.class.getMethod("size"));
                put(out, "name()", Item.class.getMethod("name"));
                put(out, "size(int)", Item.Builder.class.getMethod("size", int.class));
                put(out, "name(String)", Item.Builder.class.getMethod("name", String.class));
                put(out, "flat sku()", Item.class.getMethod("sku"));
                put(out, "flat code()", Item.class.getMethod("code"));
                put(out, "flat sku(String)", Item.Builder.class.getMethod("sku", String.class));
                put(out, "view sku()", MetaView.class.getMethod("sku"));
                put(out, "view code()", MetaView.class.getMethod("code"));
                put(out, "GoneValue", Class.forName("shop.Item$Kind$GoneValue"));
                put(out, "KeptValue", Class.forName("shop.Item$Kind$KeptValue"));
                return out;
              }

              private static void put(Map<String, Boolean> out, String name, AnnotatedElement e) {
                out.put(name, e.isAnnotationPresent(Deprecated.class));
              }
            }
            """);

    assertEquals(
        Map.ofEntries(
            Map.entry("size()", true),
            Map.entry("name()", false),
            Map.entry("size(int)", true),
            Map.entry("name(String)", false),
            Map.entry("flat sku()", true),
            Map.entry("flat code()", false),
            Map.entry("flat sku(String)", true),
            Map.entry("view sku()", true),
            Map.entry("view code()", false),
            Map.entry("GoneValue", true),
            Map.entry("KeptValue", false)),
        deprecated);
  }

  @Test
  void onlyAFileThatCanReachADeprecationSuppressesTheWarning() {
    FileDescriptorProto plain =
        file("plain.proto")
            .addMessageType(message("Plain", field("text", 1, Type.TYPE_STRING)))
            .build();
    Map<String, String> sources =
        ViewSchemas.generate(
            "graphql=on", List.of(types(), shop(), plain), TYPES, ViewSchemas.SHOP, "plain.proto");

    sources.forEach((path, source) -> {
      if (path.contains("Plain")) {
        assertFalse(source.contains("\"deprecation\""), path);
      }
    });
    assertTrue(sources.getOrDefault("shop/Item.java", "").contains("\"deprecation\""));
    assertTrue(sources.getOrDefault("shop/ItemAvro.java", "").contains("\"deprecation\""));
  }
}
