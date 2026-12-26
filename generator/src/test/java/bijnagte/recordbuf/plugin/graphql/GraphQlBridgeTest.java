package bijnagte.recordbuf.plugin.graphql;

import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.OTHER_FILE;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.CodeGenerator;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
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

  private static FileDescriptorProto graphqlOn(FileDescriptorProto file) {
    return file.toBuilder()
        .setOptions(
            GraphQlFixtures.file(file.getName(), file.getPackage(), true, null).getOptions())
        .build();
  }

  @Test
  void theFileOptionHasNoEffectWhenTheRunTurnsJacksonOff() {
    Map<String, String> files = generate("avro=off,jackson=off", graphqlOn(OTHER));

    assertEquals(generate("avro=off,jackson=off", OTHER), files);
    assertTrue(files.containsKey("other/Badge.java"), files.keySet().toString());
  }

  @Test
  void askingForGraphQlAndNoJacksonInTheRunFailsNamingBothSettings() {
    for (FileDescriptorProto file : List.of(OTHER, graphqlOn(OTHER))) {
      IllegalStateException e =
          assertThrows(
              IllegalStateException.class, () -> generate("avro=off,graphql=on,jackson=off", file));

      String message = Objects.requireNonNull(e.getMessage(), "exception message should be set");
      assertTrue(message.contains("graphql=on"), message);
      assertTrue(message.contains("jackson=off"), message);
      assertTrue(message.contains(OTHER_FILE), message);
    }
  }

  @Test
  void aFileThatTurnsGraphQlOffIsFineInARunThatAsksForItWithoutJackson() {
    FileDescriptorProto optedOut =
        OTHER.toBuilder()
            .setOptions(GraphQlFixtures.file(OTHER_FILE, "other", false, null).getOptions())
            .build();

    Map<String, String> files = generate("avro=off,graphql=on,jackson=off", optedOut);

    assertTrue(files.keySet().stream().noneMatch(n -> n.endsWith(".graphqls")));
  }

  @Test
  void aFileThatTurnsJacksonOffItselfStillFailsInARunWithoutJackson() {
    FileDescriptorProto noJackson =
        OTHER.toBuilder()
            .setOptions(GraphQlFixtures.file(OTHER_FILE, "other", true, false).getOptions())
            .build();

    IllegalStateException e =
        assertThrows(
            IllegalStateException.class, () -> generate("avro=off,jackson=off", noJackson));

    String message = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(message.contains("recordbuf.graphql"), message);
    assertTrue(message.contains("recordbuf.jackson = false"), message);
  }

  @Test
  void anRpcRequestFromAnImportedFileIsFineWhenTheRunTurnsJacksonOff() {
    FileDescriptorProto service =
        GraphQlFixtures.file("service.proto", "svc", true, null)
            .addService(
                ServiceDescriptorProto.newBuilder()
                    .setName("Badges")
                    .addMethod(
                        MethodDescriptorProto.newBuilder()
                            .setName("Save")
                            .setInputType(".other.Badge")
                            .setOutputType(".other.Badge")))
            .build();
    CodeGeneratorResponse response =
        new CodeGenerator()
            .generate(
                GraphQlFixtures.request(
                    "avro=off,jackson=off", List.of("service.proto"), OTHER, service));

    assertEquals(
        List.of("svc/BadgesGrpc.java"),
        response.getFileList().stream()
            .map(CodeGeneratorResponse.File::getName)
            .filter(n -> n.endsWith("Grpc.java") || n.contains("graphql"))
            .toList());
  }

  @Test
  void anInputTypeInAFileWithoutJacksonFailsSayingSo() {
    FileDescriptorProto usesBadge =
        GraphQlFixtures.file("uses.proto", "uses", true, true)
            .addMessageType(
                GraphQlFixtures.withUsage(
                    message("Award", GraphQlFixtures.messageField("badge", 1, ".other.Badge")), 2))
            .build();

    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> generate("avro=off,jackson=off", graphqlOn(OTHER), usesBadge));

    String message = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(message.contains("other.Badge"), message);
    assertTrue(message.contains(OTHER_FILE + " has Jackson off"), message);
  }

  @Test
  void twoFilesMappingToTheSameSchemaAndWiringPathsFailGeneration() {
    FileDescriptorProto first = batch("a/batch.proto");
    FileDescriptorProto second = batch("b/batch.proto");

    IllegalStateException e =
        assertThrows(
            IllegalStateException.class, () -> generate("avro=off,graphql=on", first, second));

    String message = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(message.contains("a/batch.proto"), message);
    assertTrue(message.contains("b/batch.proto"), message);
    assertTrue(message.contains("graphql/shop/batch.graphqls"), message);
  }

  @Test
  void twoFilesWithTheSameStemInDifferentJavaPackagesAreFine() {
    FileDescriptorProto first = batch("a/batch.proto");
    FileDescriptorProto second =
        FileDescriptorProto.newBuilder(batch("b/batch.proto"))
            .setOptions(FileOptions.newBuilder().setJavaPackage("elsewhere").build())
            .build();

    Map<String, String> files = generate("avro=off,graphql=on", first, second);

    assertTrue(files.containsKey("graphql/shop/batch.graphqls"), files.keySet().toString());
    assertTrue(files.containsKey("graphql/elsewhere/batch.graphqls"), files.keySet().toString());
  }

  @Test
  void twoFilesWithTheSameStemAreFineWhenOnlyOneHasGraphQlOn() {
    FileDescriptorProto first = batch("a/batch.proto");
    FileDescriptorProto second =
        FileDescriptorProto.newBuilder(batch("b/batch.proto"))
            .setOptions(GraphQlFixtures.file("b/batch.proto", "shop", false, null).getOptions())
            .build();

    Map<String, String> files = generate("avro=off,graphql=on", first, second);

    assertTrue(files.containsKey("graphql/shop/batch.graphqls"), files.keySet().toString());
  }

  @Test
  void aServiceRequestTypeOfAFileThatIsNotGeneratedFailsGenerationNamingMessageAndFile() {
    FileDescriptorProto search =
        GraphQlFixtures.file("search/search.proto", "search", null, null)
            .addMessageType(message("Query", stringField("text", 1)))
            .build();
    FileDescriptorProto service =
        GraphQlFixtures.file("service/service.proto", "service", null, null)
            .addMessageType(message("Reply", stringField("id", 1)))
            .addService(
                ServiceDescriptorProto.newBuilder()
                    .setName("Finder")
                    .addMethod(
                        MethodDescriptorProto.newBuilder()
                            .setName("Find")
                            .setInputType(".search.Query")
                            .setOutputType(".service.Reply")))
            .build();

    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () ->
                new CodeGenerator()
                    .generate(
                        GraphQlFixtures.request(
                            "avro=off,graphql=on",
                            List.of("service/service.proto"),
                            search,
                            service)));

    String message = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(message.contains("search.Query"), message);
    assertTrue(message.contains("search/search.proto"), message);
    assertTrue(message.contains("not generated"), message);
  }

  /** A file in package {@code shop} with a single message named after its path. */
  private static FileDescriptorProto batch(String fileName) {
    String message = fileName.startsWith("a/") ? "AlphaBatch" : "BetaBatch";
    return GraphQlFixtures.file(fileName, "shop", null, null)
        .addMessageType(message(message, stringField("id", 1)))
        .build();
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
