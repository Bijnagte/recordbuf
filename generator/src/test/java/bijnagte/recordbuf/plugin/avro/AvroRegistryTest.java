package bijnagte.recordbuf.plugin.avro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Enum;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/**
 * The {@link AvroRegistry}'s graph walk, naming, and fail-loud contract.
 *
 * <p>Fixtures are hand-built model objects; field references are the fully-qualified proto names
 * the loader puts in a {@code typeUrl} (the registry does not re-derive short names).
 */
class AvroRegistryTest {

  private static Field field(String name, int number, String typeUrl) {
    return Field.builder()
        .name(name)
        .javaName(javaName(name))
        .number(number)
        .label(FieldLabel.OPTIONAL)
        .shape(shapeFor(typeUrl))
        .type(TypeRef.of(typeUrl))
        .jsonName("jsonName")
        .build();
  }

  private static Field mapField(String name, String keyType, String valueType) {
    return Field.builder()
        .name(name)
        .javaName(javaName(name))
        .number(1)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.map(keyType, shapeFor(valueType)))
        .type(
            TypeRef.named("java.util", "Map")
                .withGenerics(TypeRef.of(keyType), TypeRef.of(valueType)))
        .jsonName("jsonName")
        .build();
  }

  private static Message message(String name, String pkg, Field... fields) {
    return Message.builder()
        .name(name)
        .type(TypeRef.named(pkg, name))
        .fields(List.of(fields))
        .build();
  }

  private static ProtoFile file(String fileName, String pkg, Message... messages) {
    return ProtoFile.builder()
        .fileName(fileName)
        .protoPackage(pkg)
        .javaPackage("")
        .messages(List.of(messages))
        .featureOptions(Map.of(Feature.AVRO, false))
        .build();
  }

  /** A {@link #file} variant on a {@code recordbuf.jackson}-enabled file (the U9 envelope path). */
  private static ProtoFile jacksonFile(String fileName, String pkg, Message... messages) {
    return ProtoFile.builder()
        .fileName(fileName)
        .protoPackage(pkg)
        .javaPackage("")
        .messages(List.of(messages))
        .featureOptions(Map.of(Feature.AVRO, false))
        .jackson(true)
        .build();
  }

  private static FileTable tableOf(FileDescriptorProto... files) {
    FileTable table = new FileTable();
    table.addAll(List.of(files));
    return table;
  }

  private static FileDescriptorProto fdp(String fileName, String pkg, String... messages) {
    FileDescriptorProto.Builder b =
        FileDescriptorProto.newBuilder().setSyntax("proto3").setName(fileName).setPackage(pkg);
    for (String m : messages) {
      b.addMessageType(DescriptorProto.newBuilder().setName(m));
    }
    return b.build();
  }

  private static FieldShape.ElementShape shapeFor(String type) {
    if (type.endsWith(".Color") || type.endsWith(".Status")) {
      return FieldTestShapes.enumOf(type);
    }
    if (type.startsWith("google.protobuf.")
        || type.startsWith("p.")
        || type.startsWith("a.")
        || type.startsWith("b.")
        || type.startsWith("q.")) {
      return FieldTestShapes.message(type);
    }
    return FieldTestShapes.scalar(type);
  }

  private static String javaName(String protoName) {
    return protoName;
  }

  @Test
  void rootIsNamedAndNamespaced() throws Exception {
    Message root = message("Sample", "p", field("title", 1, "string"));
    AvroRegistry registry = AvroRegistry.build(file("a.proto", "p", root), root, null);

    assertEquals("SampleAvro", registry.nameOf(root));
    assertEquals("p.Sample", registry.fqnOf(root));
    assertEquals("p", registry.namespaceOfMessage(root));
    assertEquals("p", registry.documentNamespace());
    assertEquals(AvroRegistry.UNKNOWN_FIELDS_ENTRY, registry.entryRecordName("p"));
    assertEquals(List.of("p"), List.copyOf(registry.namespaces()));
    assertEquals(List.of("p.Sample"), List.copyOf(registry.protoFqns()));
  }

  @Test
  void everyReachableNamespaceGetsItsOwnUnknownFieldEntry() throws Exception {
    Message root = message("Sample", "p", field("thing", 1, "b.Thing"));
    FileTable table = tableOf(fdp("b.proto", "b", "Thing"));

    AvroRegistry registry = AvroRegistry.build(file("a.proto", "p", root), root, table);

    assertEquals(List.of("p", "b"), List.copyOf(registry.namespaces()));
    assertEquals(AvroRegistry.UNKNOWN_FIELDS_ENTRY, registry.entryRecordName("p"));
    assertEquals(AvroRegistry.UNKNOWN_FIELDS_ENTRY, registry.entryRecordName("b"));
    assertThrows(IllegalArgumentException.class, () -> registry.entryRecordName("elsewhere"));
  }

  @Test
  void aFieldKnowsTheNamespaceOfItsDeclaringMessage() throws Exception {
    Message root = message("Sample", "p", field("thing", 1, "b.Thing"));
    Field stray = field("stray", 1, "int32");
    AvroRegistry registry =
        AvroRegistry.build(file("a.proto", "p", root), root, tableOf(fdp("b.proto", "b", "Thing")));

    assertEquals("p", registry.namespaceOfField(root.fields().get(0)));
    assertThrows(AvroUnsupportedException.class, () -> registry.namespaceOfField(stray));
  }

  @Test
  void aNamespaceDefinesTheOneofValueWrapperOnlyWhenItsRecordsRideIt() throws Exception {
    FileDescriptorProto thingFile =
        FileDescriptorProto.newBuilder()
            .setSyntax("proto3")
            .setName("b.proto")
            .setPackage("b")
            .addMessageType(
                DescriptorProto.newBuilder()
                    .setName("Thing")
                    .addOneofDecl(OneofDescriptorProto.newBuilder().setName("pick"))
                    .addField(
                        FieldDescriptorProto.newBuilder()
                            .setName("label")
                            .setNumber(1)
                            .setType(FieldDescriptorProto.Type.TYPE_STRING)
                            .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)
                            .setOneofIndex(0)))
            .build();
    Message root = message("Sample", "p", field("thing", 1, "b.Thing"));

    AvroRegistry registry =
        AvroRegistry.build(file("a.proto", "p", root), root, tableOf(thingFile));

    assertFalse(registry.hasOneofValueIn("p"));
    assertTrue(registry.hasOneofValueIn("b"));
  }

  @Test
  void aDedicatedOneofWrapperThatCollidesWithAReachableRecordFailsLoud() throws Exception {
    Oneof pair =
        Oneof.builder()
            .name("pair")
            .iface(TypeRef.named("p", "Duo").sub("Pair"))
            .descriptor(OneofDescriptorProto.newBuilder().setName("pair").build())
            .parentDescriptor(DescriptorProto.newBuilder().setName("Duo").build())
            .members(List.of(field("left", 1, "b.Thing"), field("right", 2, "b.Thing")))
            .build();
    Message root =
        Message.builder()
            .name("Duo")
            .type(TypeRef.named("p", "Duo"))
            .fields(List.of(field("clash", 3, "p.DuoPairValue")))
            .oneofs(List.of(pair))
            .build();
    // This message's record is DuoPairValueAvro, the name Duo.pair's wrapper would take.
    Message clash = message("DuoPairValue", "p", field("n", 1, "int32"));
    FileTable table = tableOf(fdp("b.proto", "b", "Thing"));

    AvroUnsupportedException e =
        assertThrows(
            AvroUnsupportedException.class,
            () -> AvroRegistry.build(file("a.proto", "p", root, clash), root, table));

    String text = Objects.requireNonNull(e.getMessage());
    assertTrue(text.contains("DuoPairValueAvro"), text);
    assertTrue(text.contains("oneof pair of message Duo"), text);
  }

  @Test
  void walksNestedSiblingsAndImports() throws Exception {
    Message card = message("Card", "p", field("number", 1, "string"));
    Message address = message("Address", "p", field("street", 1, "string"));
    Message root =
        Message.builder()
            .name("Person")
            .type(TypeRef.named("p", "Person"))
            .fields(
                List.of(
                    field("address", 1, "p.Person.Address"),
                    field("card", 2, "p.Card"),
                    field("thing", 3, "b.Thing")))
            .nestedMessages(List.of(address))
            .build();
    FileTable table = tableOf(fdp("b.proto", "b", "Thing"));

    AvroRegistry registry = AvroRegistry.build(file("a.proto", "p", root, card), root, table);

    assertTrue(registry.protoFqns().contains("p.Person"), "root walked");
    assertTrue(registry.protoFqns().contains("p.Person.Address"), "nested walked");
    assertTrue(registry.protoFqns().contains("p.Card"), "sibling walked");
    assertTrue(registry.protoFqns().contains("b.Thing"), "import walked");
    assertEquals("AddressAvro", registry.nameOf("p.Person.Address"));
    assertEquals("CardAvro", registry.nameOf("p.Card"));
    assertEquals("ThingAvro", registry.nameOf("b.Thing"));
    assertEquals("p", registry.namespaceOf("p.Card"));
    assertEquals("b", registry.namespaceOf("b.Thing"));
    assertNotNull(registry.messageOf("b.Thing"));
    assertNotEquals(
        registry.namespaceOf("p.Card"),
        registry.namespaceOf("b.Thing"),
        "import keeps its package");
  }

  @Test
  void enumReferenceIsIndexedNotWalked() throws Exception {
    Enum color =
        Enum.builder()
            .name("Color")
            .constants(List.of(Enum.EnumConstant.builder().name("RED").number(1).build()))
            .build();
    Message root = message("Sample", "p", field("color", 1, "p.Color"));
    ProtoFile pf =
        ProtoFile.builder()
            .fileName("a.proto")
            .protoPackage("p")
            .javaPackage("")
            .messages(List.of(root))
            .enums(List.of(color))
            .featureOptions(Map.of(Feature.AVRO, false))
            .build();

    AvroRegistry registry = AvroRegistry.build(pf, root, null);

    assertTrue(registry.isEnum("p.Color"));
    assertEquals(List.of("p.Sample"), List.copyOf(registry.protoFqns()));
  }

  @Test
  void wktReferencesContributeNoDefinitions() throws Exception {
    Message root =
        message(
            "Sample",
            "p",
            field("at", 1, "google.protobuf.Timestamp"),
            field("for", 2, "google.protobuf.Duration"),
            field("note", 3, "google.protobuf.StringValue"));

    AvroRegistry registry = AvroRegistry.build(file("a.proto", "p", root), root, null);

    assertEquals(List.of("p.Sample"), List.copyOf(registry.protoFqns()));
    assertFalse(registry.isEnum("google.protobuf.Timestamp"));
  }

  @Test
  void dynamicWktFailsLoud() throws Exception {
    Message root = message("Sample", "p", field("payload", 1, "google.protobuf.Any"));

    assertThrows(
        AvroUnsupportedException.class,
        () -> AvroRegistry.build(file("a.proto", "p", root), root, null));
  }

  @Test
  void jacksonOnDynamicWktEnvelopesWithoutContributingARecord() throws Exception {
    Message root =
        message(
            "Sample",
            "p",
            field("s", 1, "google.protobuf.Struct"),
            field("a", 2, "google.protobuf.Any"),
            field("v", 3, "google.protobuf.Value"));

    AvroRegistry registry = AvroRegistry.build(jacksonFile("a.proto", "p", root), root, null);

    assertTrue(registry.hasEnvelopeIn("p"));
    assertEquals(AvroRegistry.DYNAMIC_WKT_ENTRY, registry.dynamicWktEntryName("p"));
    assertEquals(
        AvroRegistry.DYNAMIC_WKT_ENTRY, registry.dynamicWktEntryName(root.fields().get(0)));
    assertTrue(registry.isEnvelopeField(root.fields().get(0)));
    // Only the root record is emitted (the envelope contributes a shared definition, not a walk).
    assertEquals(List.of("p.Sample"), List.copyOf(registry.protoFqns()));
  }

  @Test
  void jacksonOffDynamicWktStillFailsLoud() throws Exception {
    Message root = message("Sample", "p", field("payload", 1, "google.protobuf.Struct"));

    assertThrows(
        AvroUnsupportedException.class,
        () -> AvroRegistry.build(file("a.proto", "p", root), root, null));
  }

  @Test
  void jacksonOnDynamicWktMapValueFailsLoud() throws Exception {
    Message root = message("Sample", "p", mapField("entries", "string", "google.protobuf.Value"));

    assertThrows(
        AvroUnsupportedException.class,
        () -> AvroRegistry.build(jacksonFile("a.proto", "p", root), root, null));
  }

  @Test
  void danglingMessageReferenceFailsLoud() throws Exception {
    Message root = message("Sample", "p", field("mystery", 1, "q.Mystery"));

    assertThrows(
        AvroUnsupportedException.class,
        () -> AvroRegistry.build(file("a.proto", "p", root), root, null));
  }

  @Test
  void sameNameDifferentPackagesAreBothNamed() throws Exception {
    Message root = message("Sample", "p", field("a", 1, "a.Thing"), field("b", 2, "b.Thing"));
    FileTable table = tableOf(fdp("a.proto", "a", "Thing"), fdp("b.proto", "b", "Thing"));

    AvroRegistry registry = AvroRegistry.build(file("p.proto", "p", root), root, table);

    assertEquals("ThingAvro", registry.nameOf("a.Thing"));
    assertEquals("ThingAvro", registry.nameOf("b.Thing"));
    assertEquals("a", registry.namespaceOf("a.Thing"));
    assertEquals("b", registry.namespaceOf("b.Thing"));
  }

  @Test
  void sameNameSameNamespaceIsDisambiguatedByParentPrefix() throws Exception {
    Message thingA = message("Thing", "p", field("x", 1, "int32"));
    Message thingB = message("Thing", "p", field("y", 2, "int32"));
    Message parentA =
        Message.builder()
            .name("ParentA")
            .type(TypeRef.named("p", "ParentA"))
            .fields(List.of(field("t", 1, "p.ParentA.Thing")))
            .nestedMessages(List.of(thingA))
            .build();
    Message parentB =
        Message.builder()
            .name("ParentB")
            .type(TypeRef.named("p", "ParentB"))
            .fields(List.of(field("t", 1, "p.ParentB.Thing")))
            .nestedMessages(List.of(thingB))
            .build();
    Message root = message("Sample", "p", field("a", 1, "p.ParentA"), field("b", 2, "p.ParentB"));

    AvroRegistry registry =
        AvroRegistry.build(file("a.proto", "p", root, parentA, parentB), root, null);

    String nameA = registry.nameOf("p.ParentA.Thing");
    String nameB = registry.nameOf("p.ParentB.Thing");
    assertNotNull(nameA);
    assertNotNull(nameB);
    assertNotEquals(nameA, nameB, "same-namespace collision must be disambiguated");
    assertTrue(nameA.endsWith("ThingAvro"));
    assertTrue(nameB.endsWith("ThingAvro"));
  }

  @Test
  void oneofMessageMembersAreWalked() throws Exception {
    Message card = message("Card", "p", field("number", 1, "string"));
    Field member = field("card", 7, "p.Card");
    Oneof choice =
        Oneof.builder()
            .name("choice")
            .iface(TypeRef.named("p", "Choice"))
            .descriptor(OneofDescriptorProto.newBuilder().setName("choice").build())
            .parentDescriptor(DescriptorProto.newBuilder().setName("Sample").build())
            .members(List.of(member))
            .build();
    Message root =
        Message.builder()
            .name("Sample")
            .type(TypeRef.named("p", "Sample"))
            .fields(List.of(field("id", 1, "int32")))
            .oneofs(List.of(choice))
            .build();

    AvroRegistry registry = AvroRegistry.build(file("a.proto", "p", root, card), root, null);

    assertTrue(registry.protoFqns().contains("p.Card"));
  }

  @Test
  void mapValueMessageIsWalked() throws Exception {
    Message card = message("Card", "p", field("number", 1, "string"));
    Message root = message("Sample", "p", mapField("cards", "string", "p.Card"));

    AvroRegistry registry = AvroRegistry.build(file("a.proto", "p", root, card), root, null);

    assertTrue(registry.protoFqns().contains("p.Card"));
  }

  @Test
  void mapValueEnumIsIndexedNotWalked() throws Exception {
    Enum color =
        Enum.builder()
            .name("Color")
            .constants(List.of(Enum.EnumConstant.builder().name("RED").number(1).build()))
            .build();
    Message root = message("Sample", "p", mapField("colors", "string", "p.Color"));
    ProtoFile pf =
        ProtoFile.builder()
            .fileName("a.proto")
            .protoPackage("p")
            .javaPackage("")
            .messages(List.of(root))
            .enums(List.of(color))
            .featureOptions(Map.of(Feature.AVRO, false))
            .build();

    AvroRegistry registry = AvroRegistry.build(pf, root, null);

    assertTrue(registry.isEnum("p.Color"));
    assertEquals(List.of("p.Sample"), List.copyOf(registry.protoFqns()));
  }

  @Test
  void nullTableDegradesToSameFileResolution() throws Exception {
    Message card = message("Card", "p", field("number", 1, "string"));
    Message address = message("Address", "p", field("street", 1, "string"));
    Message root =
        Message.builder()
            .name("Person")
            .type(TypeRef.named("p", "Person"))
            .fields(List.of(field("card", 1, "p.Card"), field("address", 2, "p.Person.Address")))
            .nestedMessages(List.of(address))
            .build();

    AvroRegistry registry = AvroRegistry.build(file("a.proto", "p", root, card), root, null);

    assertEquals(3, registry.protoFqns().size());
    assertNull(registry.nameOf("b.Thing"));
  }

  @Test
  void cycleClosingFieldsAreTheSingularReferencesOnACycle() throws Exception {
    Message node = message("Node", "p", field("child", 1, "p.Node"), field("a", 2, "p.A"));
    Message a = message("A", "p", field("b", 1, "p.B"));
    Message b = message("B", "p", field("a", 1, "p.A"));

    AvroRegistry registry = AvroRegistry.build(file("a.proto", "p", node, a, b), node, null);

    // Node reaches itself through child, so child closes its own cycle; A and B close theirs.
    assertTrue(registry.isCycleClosing(node.fields().get(0)), "Node.child");
    assertTrue(registry.isCycleClosing(a.fields().get(0)), "A.b");
    assertTrue(registry.isCycleClosing(b.fields().get(0)), "B.a");
    // Node.a leads into the A/B cycle, which never returns to Node: not cycle-closing.
    assertFalse(registry.isCycleClosing(node.fields().get(1)), "Node.a");
  }

  @Test
  void identicalFieldsOfDifferentMessagesAreTrackedSeparately() throws Exception {
    // Both Node.next and Other.next are "p.Node" references with equal components; only the one
    // that closes a cycle (Node.next, through Node itself) is cycle-closing.
    Field nodeNext = field("next", 1, "p.Node");
    Message node = message("Node", "p", nodeNext);
    Message other = message("Other", "p", field("next", 1, "p.Node"));
    Message root = message("Root", "p", field("other", 1, "p.Other"));

    AvroRegistry registry = AvroRegistry.build(file("a.proto", "p", root, node, other), root, null);

    assertTrue(registry.isCycleClosing(nodeNext));
    assertFalse(registry.isCycleClosing(other.fields().get(0)));
  }
}
