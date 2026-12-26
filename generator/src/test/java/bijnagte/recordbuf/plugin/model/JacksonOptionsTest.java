package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.CodeGenerator;
import bijnagte.recordbuf.plugin.core.ViewSchemas;
import bijnagte.recordbuf.plugin.graphql.GraphQlFixtures;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofOptions;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import com.google.protobuf.UnknownFieldSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import recordbuf.RecordbufOptions;

/**
 * U2 (2026-11-20 Jackson plan): the per-file {@code recordbuf.jackson} toggle — ON by default, an
 * explicit false opts out — and the per-field / per-oneof knobs the model carries for the Jackson
 * JSON surface, read off the descriptor options. The {@code jackson} parameter is the default for a
 * file that does not set the option.
 */
@SuppressWarnings("BadImport")
class JacksonOptionsTest {

  // --- file toggle ---

  private static ProtoFile fileWithToggleVarint(int control) throws Exception {
    UnknownFieldSet uf =
        UnknownFieldSet.newBuilder()
            .addField(50004, UnknownFieldSet.Field.newBuilder().addVarint(control).build())
            .build();
    FileDescriptorProto fd =
        FileDescriptorProto.newBuilder()
            .setSyntax("proto3")
            .setName("f.proto")
            .setOptions(FileOptions.newBuilder().mergeFrom(uf.toByteArray()))
            .build();
    return Protos.load(new FileTable(""), "pkg", fd);
  }

  @Test
  void fileToggleVarintPath() throws Exception {
    assertTrue(fileWithToggleVarint(1).jackson());
    assertEquals(false, fileWithToggleVarint(0).jackson());
    // absent → true (default ON: a file without the option generates the Jackson surface; only an
    // explicit false opts out).
    FileDescriptorProto fd =
        FileDescriptorProto.newBuilder().setSyntax("proto3").setName("f.proto").build();
    assertTrue(Protos.load(new FileTable(""), "pkg", fd).jackson());
  }

  // --- per-oneof json_oneof ---

  private static FileDescriptorProto fileWithField(DescriptorProto msg, boolean jacksonEnabled)
      throws Exception {
    FileOptions.Builder fileOpts = FileOptions.newBuilder();
    // Always write the file toggle explicitly (1 = on, 0 = explicit opt-out): with the default-ON
    // resolution, "absent" and "false" are no longer equivalent.
    UnknownFieldSet uf =
        UnknownFieldSet.newBuilder()
            .addField(
                50004, UnknownFieldSet.Field.newBuilder().addVarint(jacksonEnabled ? 1 : 0).build())
            .build();
    fileOpts.mergeFrom(uf.toByteArray());
    FileDescriptorProto fd =
        FileDescriptorProto.newBuilder()
            .setSyntax("proto3")
            .setName("f.proto")
            .setPackage("pkg")
            .setOptions(fileOpts.build())
            .addMessageType(msg)
            .build();
    return fd;
  }

  private static OneofDescriptorProto oneofWithDiscriminator(String name, String value) {
    OneofOptions opts =
        OneofOptions.newBuilder().setExtension(RecordbufOptions.jsonOneof, value).build();
    return OneofDescriptorProto.newBuilder().setName(name).setOptions(opts).build();
  }

  private static Oneof loadOneof(String name, String discriminator, boolean enabled)
      throws Exception {
    DescriptorProto msg =
        DescriptorProto.newBuilder()
            .setName("Doc")
            .addOneofDecl(oneofWithDiscriminator(name, discriminator))
            .addField(
                FieldDescriptorProto.newBuilder()
                    .setName("a")
                    .setNumber(1)
                    .setLabel(Label.LABEL_OPTIONAL)
                    .setType(Type.TYPE_STRING)
                    .setOneofIndex(0)
                    .build())
            .build();
    ProtoFile pf = Protos.load(new FileTable(""), "pkg", fileWithField(msg, enabled));
    return pf.messages().get(0).oneofs().get(0);
  }

  @Test
  void oneofDiscriminatorResolvesOnEnabledFile() throws Exception {
    assertEquals("kind", loadOneof("choice", "kind", true).jsonOneof());
  }

  @Test
  void oneofDiscriminatorHasNoEffectWithJacksonOff() throws Exception {
    assertNull(loadOneof("choice", "kind", false).jsonOneof());
  }

  // --- per-field json_name ---

  private static Field loadRenamedField(boolean enabled) throws Exception {
    DescriptorProto msg =
        RelationDescriptors.message(
                "Doc",
                RelationDescriptors.withJsonName(
                    RelationDescriptors.stringField("full_name", 1), "label"))
            .build();
    ProtoFile pf = Protos.load(new FileTable(""), "pkg", fileWithField(msg, enabled));
    return pf.messages().get(0).fields().get(0);
  }

  @Test
  void jsonNameRenamesOnlyWithJacksonOn() throws Exception {
    assertEquals("label", loadRenamedField(true).jsonName());
    assertEquals("fullName", loadRenamedField(false).jsonName());
  }

  // --- the jackson parameter ---

  private static final List<String> JACKSON_PACKAGES =
      List.of("tools.jackson", "com.fasterxml.jackson", "bijnagte.recordbuf.json");

  private static final String PET_FILE = "pets/pet.proto";

  /** A file with a renamed field, a oneof with a named discriminator and a service. */
  private static FileDescriptorProto petFile(@Nullable Boolean jackson) {
    DescriptorProto.Builder pet =
        RelationDescriptors.message(
            "Pet",
            RelationDescriptors.withJsonName(
                RelationDescriptors.stringField("name", 1), "displayName"),
            GraphQlFixtures.messageField("born", 2, GraphQlFixtures.TIMESTAMP),
            GraphQlFixtures.scalar("photo", 3, Type.TYPE_BYTES));
    GraphQlFixtures.withOneof(
        pet,
        "kind",
        GraphQlFixtures.messageField("dog", 4, ".pets.Dog"),
        RelationDescriptors.stringField("sku", 5));
    GraphQlFixtures.withJsonOneof(pet, "kind", "type");
    return GraphQlFixtures.file(PET_FILE, "pets", null, jackson)
        .addMessageType(pet)
        .addMessageType(
            RelationDescriptors.message("Dog", RelationDescriptors.stringField("breed", 1)))
        .addService(
            ServiceDescriptorProto.newBuilder()
                .setName("PetService")
                .addMethod(
                    MethodDescriptorProto.newBuilder()
                        .setName("Save")
                        .setInputType(".pets.Pet")
                        .setOutputType(".pets.Dog")))
        .build();
  }

  private static Map<String, String> generate(
      String parameter, List<String> toGenerate, FileDescriptorProto... files) {
    Map<String, String> out = new TreeMap<>();
    new CodeGenerator()
        .generate(GraphQlFixtures.request(parameter, toGenerate, files))
        .getFileList()
        .forEach(f -> out.put(f.getName(), f.getContent()));
    return out;
  }

  private static void assertNoJackson(Map<String, String> files) {
    files.forEach((name, content) ->
        JACKSON_PACKAGES.forEach(p -> assertFalse(content.contains(p), name + " mentions " + p)));
  }

  @Test
  void theParameterTurnsJacksonOffForAFileThatDoesNotSetIt() {
    for (String modes : List.of("", ",proto_mode=both,avro_mode=native", ",native_image=on")) {
      Map<String, String> files = generate("jackson=off" + modes, List.of(PET_FILE), petFile(null));

      assertTrue(
          files.keySet().stream().anyMatch(n -> n.endsWith("/Pet.java")),
          files.keySet().toString());
      assertTrue(
          files.keySet().stream().anyMatch(n -> n.endsWith("/PetServiceGrpc.java")),
          files.keySet().toString());
      assertNoJackson(files);
    }
  }

  @Test
  void theParameterAndTheFileOptionGenerateTheSame() {
    assertEquals(
        generate("grpc=off", List.of(PET_FILE), petFile(false)),
        generate("grpc=off,jackson=off", List.of(PET_FILE), petFile(null)));
  }

  @Test
  void aFileThatTurnsJacksonOnKeepsItWithTheParameterOff() {
    Map<String, String> files = generate("jackson=off", List.of(PET_FILE), petFile(true));

    assertTrue(String.valueOf(files.get("pets/Pet.java")).contains("displayName"));
    assertEquals(generate("", List.of(PET_FILE), petFile(true)), files);
  }

  @Test
  void aStructFieldFailsNamingItsTypeAndTheSetting() {
    FileDescriptorProto file =
        GraphQlFixtures.file("doc.proto", "pets", null, null)
            .addMessageType(
                RelationDescriptors.message(
                    "Doc", GraphQlFixtures.messageField("extra", 1, ".google.protobuf.Struct")))
            .build();

    String m = failureOf("jackson=off", List.of("doc.proto"), file);

    assertTrue(m.contains("google.protobuf.Struct"), m);
    assertTrue(m.contains("jackson=off"), m);
    assertTrue(m.contains("recordbuf.jackson = true"), m);
  }

  private static String failureOf(
      String parameter, List<String> toGenerate, FileDescriptorProto... files) {
    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> generate(parameter, toGenerate, files));
    return Objects.requireNonNull(e.getMessage(), "exception message should be set");
  }

  /** A view in a file of its own, holding {@code leaves}. */
  private static FileDescriptorProto viewFile(FieldDescriptorProto.Builder... leaves) {
    return GraphQlFixtures.file("ids.proto", "ids", null, null)
        .addMessageType(ViewSchemas.view("PetId", leaves))
        .build();
  }

  private static FileDescriptorProto compositeFile() {
    return GraphQlFixtures.file("composite.proto", "pets", null, null)
        .addMessageType(
            RelationDescriptors.message(
                "Pet",
                ViewSchemas.flat("pet_id", 1, "PetId", true).setTypeName(".ids.PetId"),
                RelationDescriptors.stringField("nickname", 2)))
        .build();
  }

  @Test
  void aCompositeAndItsImportedViewFollowTheParameter() {
    Map<String, String> files =
        generate(
            "jackson=off",
            List.of("composite.proto"),
            viewFile(
                RelationDescriptors.withJsonName(
                    RelationDescriptors.stringField("id", 1), "petId")),
            compositeFile());
    assertTrue(files.containsKey("pets/Pet.java"), files.keySet().toString());
    assertNoJackson(files);

    // The imported view is loaded with the setting too.
    String m =
        failureOf(
            "jackson=off",
            List.of("composite.proto"),
            viewFile(GraphQlFixtures.messageField("extra", 1, ".google.protobuf.Struct")),
            compositeFile());
    assertTrue(m.contains("google.protobuf.Struct"), m);
  }

  // --- JSON names clash only where there is JSON ---

  @Test
  void aJsonNameClashInACompositeFailsOnlyWithJacksonOn() {
    FileDescriptorProto view =
        viewFile(
            RelationDescriptors.withJsonName(RelationDescriptors.stringField("id", 1), "nickname"));

    String m = failureOf("", List.of("composite.proto"), view, compositeFile());
    assertTrue(m.contains("nickname"), m);

    // The view's own file keeps Jackson, so its json_name holds there and not in the composite.
    FileDescriptorProto jacksonView =
        view.toBuilder()
            .setOptions(GraphQlFixtures.file("ids.proto", "ids", null, true).getOptions())
            .build();
    assertNoJackson(
        generate("jackson=off", List.of("composite.proto"), jacksonView, compositeFile()));
  }

  @Test
  void anEdgeNamedLikeAFieldFailsOnlyWithJacksonOn() {
    FileDescriptorProto file =
        GraphQlFixtures.file("orders.proto", "pets", null, null)
            .addMessageType(
                RelationDescriptors.message("Pet", RelationDescriptors.stringField("id", 1)))
            .addMessageType(
                RelationDescriptors.message(
                    "Order",
                    RelationDescriptors.withRef(
                        RelationDescriptors.stringField("pet_id", 1), "Pet", "pet", null),
                    RelationDescriptors.withJsonName(
                        RelationDescriptors.stringField("label", 2), "pet")))
            .build();

    String m = failureOf("", List.of("orders.proto"), file);
    assertTrue(m.contains("edge"), m);
    assertNoJackson(generate("jackson=off", List.of("orders.proto"), file));
  }

  // --- legacy json_ignored tag (removed in v0.4.0) ---

  @Test
  void aLegacyJsonIgnoredTagFailsWithTheMigrationMessage() throws Exception {
    // Tag 50007 was (recordbuf.json_ignored), removed in v0.4.0. A descriptor built against an
    // older recordbuf_options.proto still carries it as an unknown field; it must fail loud, not
    // silently drop the setting.
    DescriptorProto msg =
        DescriptorProto.newBuilder()
            .setName("Doc")
            .addField(
                FieldDescriptorProto.newBuilder()
                    .setName("secret")
                    .setNumber(1)
                    .setLabel(Label.LABEL_OPTIONAL)
                    .setType(Type.TYPE_STRING)
                    .setOptions(
                        FieldOptions.newBuilder()
                            .mergeFrom(
                                UnknownFieldSet.newBuilder()
                                    .addField(
                                        50007,
                                        UnknownFieldSet.Field.newBuilder().addVarint(1).build())
                                    .build()
                                    .toByteArray())
                            .build())
                    .build())
            .build();
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> Protos.load(new FileTable(""), "pkg", fileWithField(msg, true)));
    String m = e.getMessage();
    assertNotNull(m, "exception message should be set");
    assertTrue(m.contains("recordbuf.json_ignored"), m);
  }

  // --- the dynamic-WKT node table (U2 contract) ---

  @Test
  void nodeTableMapsDynamicWkts() {
    assertNodeFqn(TypeRefs.OBJECT_NODE.fqn(), "google.protobuf.Struct");
    assertNodeFqn(TypeRefs.JSON_NODE.fqn(), "google.protobuf.Value");
    assertNodeFqn(TypeRefs.ARRAY_NODE.fqn(), "google.protobuf.ListValue");
    assertNodeFqn(TypeRefs.JSON_NODE.fqn(), "google.protobuf.Any");
    assertNodeFqn(TypeRefs.NULL_NODE.fqn(), "google.protobuf.NullValue");
    // non-dynamic WKTs keep their native types: no node type.
    assertNull(WellKnownTypes.nodeType("google.protobuf.Timestamp"));
    assertNull(WellKnownTypes.nodeType("com.example.Foo"));
  }

  private static void assertNodeFqn(String expectedFqn, String wkt) {
    TypeRef got = WellKnownTypes.nodeType(wkt);
    assertNotNull(got, "expected a node type for " + wkt);
    assertEquals(expectedFqn, got.fqn());
  }
}
