package bijnagte.recordbuf.plugin;

import static bijnagte.recordbuf.plugin.writer.GraphQlFixtures.OTHER_FILE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.bridge.BridgeRegistry;
import bijnagte.recordbuf.plugin.writer.GraphQlFixtures;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * U3 of the GraphQL bridge plan: the bridge emits {@code graphql/<package path>/<stem>.graphqls}
 * and the wiring class for an enabled file, writes nothing for a disabled one (AE3), and refuses a
 * file that turned the Jackson surface off (AE7, R26).
 */
class GraphQlBridgeTest {

  private static final FileDescriptorProto SHOP = GraphQlFixtures.shop();
  private static final FileDescriptorProto OTHER = GraphQlFixtures.otherFile();

  private static Map<String, String> generate(String parameter, FileDescriptorProto... files) {
    List<String> toGenerate = Arrays.stream(files).map(FileDescriptorProto::getName).toList();
    CodeGeneratorResponse response =
        new CodeGenerator().generate(GraphQlFixtures.request(parameter, toGenerate, files));
    Map<String, String> out = new TreeMap<>();
    response.getFileList().forEach(f -> out.put(f.getName(), f.getContent()));
    return out;
  }

  @Test
  void theDefaultRegistryRunsAvroBeforeGraphQl() {
    // The registry is opaque; the order is visible in the response: Avro's files precede GraphQL's.
    CodeGeneratorResponse response =
        new CodeGenerator()
            .generate(GraphQlFixtures.request("graphql=on", List.of(OTHER_FILE), SHOP, OTHER));
    List<String> names =
        response.getFileList().stream().map(CodeGeneratorResponse.File::getName).toList();

    int lastAvro =
        names.stream().filter(n -> n.endsWith(".avsc")).mapToInt(names::indexOf).max().orElse(-1);
    int graphql = names.indexOf("graphql/other/other.graphqls");

    assertTrue(lastAvro >= 0 && graphql > lastAvro, names.toString());
    assertTrue(BridgeRegistry.defaultRegistry() != null);
  }

  @Test
  void flagOffAndNoFileOptionEmitsNoGraphQlOutput() {
    Map<String, String> files = generate("avro=off", SHOP, OTHER);

    assertTrue(
        files.keySet().stream().noneMatch(n -> n.endsWith(".graphqls")), files.keySet().toString());
    assertTrue(files.keySet().stream().noneMatch(n -> n.endsWith("GraphQlWiring.java")));
  }

  @Test
  void flagOffOutputIsIdenticalToTheOutputWithTheFlagExplicitlyOff() {
    assertEquals(generate("avro=off", SHOP, OTHER), generate("avro=off,graphql=off", SHOP, OTHER));
  }

  @Test
  void enablingGraphQlOnlyAddsTheSchemaAndWiringFiles() {
    Map<String, String> off = generate("avro=off", SHOP, OTHER);
    Map<String, String> on = generate("avro=off,graphql=on", SHOP, OTHER);

    Map<String, String> added = new TreeMap<>(on);
    off.keySet().forEach(added::remove);
    assertEquals(
        List.of(
            "graphql/other/other.graphqls",
            "graphql/shop/shop.graphqls",
            "other/OtherGraphQlWiring.java",
            "shop/ShopGraphQlWiring.java"),
        List.copyOf(added.keySet()));
    off.forEach((name, content) -> assertEquals(content, on.get(name), name));
  }

  @Test
  void flagOnWithTheFileOptionOffEmitsNothingForThatFile() {
    FileDescriptorProto optedOut =
        OTHER.toBuilder()
            .setOptions(GraphQlFixtures.file(OTHER_FILE, "other", false, null).getOptions())
            .build();

    Map<String, String> files = generate("avro=off,graphql=on", SHOP, optedOut);

    assertFalse(files.containsKey("graphql/other/other.graphqls"), files.keySet().toString());
    assertFalse(files.containsKey("other/OtherGraphQlWiring.java"));
    assertTrue(files.containsKey("graphql/shop/shop.graphqls"));
  }

  @Test
  void theFileOptionOnEnablesWithoutTheFlag() {
    FileDescriptorProto optedIn =
        OTHER.toBuilder()
            .setOptions(GraphQlFixtures.file(OTHER_FILE, "other", true, null).getOptions())
            .build();

    Map<String, String> files = generate("avro=off", SHOP, optedIn);

    assertTrue(files.containsKey("graphql/other/other.graphqls"), files.keySet().toString());
    assertTrue(files.containsKey("other/OtherGraphQlWiring.java"));
    assertFalse(files.containsKey("graphql/shop/shop.graphqls"));
  }

  @Test
  void theSchemaPathFollowsTheJavaPackageIncludingThePackageSuffix() {
    Map<String, String> files = generate("avro=off,graphql=on,package_suffix=.rec", SHOP, OTHER);

    assertTrue(files.containsKey("graphql/shop/rec/shop.graphqls"), files.keySet().toString());
    assertTrue(files.containsKey("shop/rec/ShopGraphQlWiring.java"));
  }

  @Test
  void aFileWithTheJacksonSurfaceOffFailsGenerationNamingBothOptions() {
    FileDescriptorProto noJackson =
        OTHER.toBuilder()
            .setOptions(GraphQlFixtures.file(OTHER_FILE, "other", true, false).getOptions())
            .build();

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> generate("avro=off", noJackson));

    String message = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(message.contains("recordbuf.graphql"), message);
    assertTrue(message.contains("recordbuf.jackson"), message);
    assertTrue(message.contains(OTHER_FILE), message);
  }

  @Test
  void aJacksonOffFileIsFineWhenGraphQlIsOffForIt() {
    FileDescriptorProto noJackson =
        OTHER.toBuilder()
            .setOptions(GraphQlFixtures.file(OTHER_FILE, "other", false, false).getOptions())
            .build();

    Map<String, String> files = generate("avro=off,graphql=on", noJackson);

    assertTrue(files.keySet().stream().noneMatch(n -> n.endsWith(".graphqls")));
  }
}
