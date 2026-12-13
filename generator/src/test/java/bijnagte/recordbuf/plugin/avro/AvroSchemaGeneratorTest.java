package bijnagte.recordbuf.plugin.avro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.avro.Schema;
import org.apache.avro.Schema.Parser;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The {@code .avsc} document: field-type mapping, the v1 WKT table, maps, oneofs, the
 * unknown-fields trailer, cross-file types, and the parse green bar (R7/R8).
 *
 * <p>The full tree is exercised end to end against the real {@link org.apache.avro} parser in
 * {@code fullDocumentParsesWithTheAvroParser} — the bridge's exact flow (types before message).
 */
class AvroSchemaGeneratorTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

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

  private static Field repeatedField(String name, int number, String typeUrl) {
    return Field.builder()
        .name(name)
        .javaName(javaName(name))
        .number(number)
        .label(FieldLabel.REPEATED)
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

  private static FileTable tableOf(FileDescriptorProto... files) {
    FileTable table = new FileTable();
    table.addAll(List.of(files));
    return table;
  }

  private static FileDescriptorProto fdp(String fileName, String pkg, String... messages) {
    FileDescriptorProto.Builder b =
        FileDescriptorProto.newBuilder().setName(fileName).setPackage(pkg);
    for (String m : messages) {
      b.addMessageType(DescriptorProto.newBuilder().setName(m));
    }
    return b.build();
  }

  private static JsonNode tree(ProtoFile pf, Message root, @Nullable FileTable table)
      throws Exception {
    return MAPPER.readTree(AvroSchemaGenerator.schema(pf, root, table));
  }

  private static JsonNode rootField(JsonNode doc, String fieldName) {
    JsonNode fields = doc.get("message").get("fields");
    for (JsonNode f : fields) {
      if (f.get("name").asString().equals(fieldName)) {
        return f;
      }
    }
    throw new AssertionError("no field named " + fieldName + " in the document's message");
  }

  /** The type of a field of a named record in the document's {@code types}. */
  private static JsonNode typeField(JsonNode types, String typeName, String fieldName) {
    JsonNode record = types.get(typeNameIndex(types, typeName));
    for (JsonNode f : record.get("fields")) {
      if (f.get("name").asString().equals(fieldName)) {
        return f.get("type");
      }
    }
    throw new AssertionError("no field " + fieldName + " in record " + typeName);
  }

  private static int typeNameIndex(JsonNode types, String name) {
    for (int i = 0; i < types.size(); i++) {
      if (types.get(i).get("name").asString().equals(name)) {
        return i;
      }
    }
    return -1;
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
  void scalarFieldsMapToAvroPrimitivesIncludingUInt64AsLong() throws Exception {
    Message root =
        message(
            "Sample",
            "p",
            field("b", 1, "bool"),
            field("i", 2, "int32"),
            field("u", 3, "uint32"),
            field("u64", 4, "uint64"),
            field("s64", 5, "sint64"),
            field("f", 6, "float"),
            field("d", 7, "double"),
            field("s", 8, "string"),
            field("bytes", 9, "bytes"));

    JsonNode doc = tree(file("a.proto", "p", root), root, null);

    assertEquals("boolean", rootField(doc, "b").get("type").asString());
    assertEquals("int", rootField(doc, "i").get("type").asString());
    assertEquals("int", rootField(doc, "u").get("type").asString());
    assertEquals("long", rootField(doc, "u64").get("type").asString());
    assertEquals("long", rootField(doc, "s64").get("type").asString());
    assertEquals("float", rootField(doc, "f").get("type").asString());
    assertEquals("double", rootField(doc, "d").get("type").asString());
    assertEquals("string", rootField(doc, "s").get("type").asString());
    assertEquals("bytes", rootField(doc, "bytes").get("type").asString());
  }

  @Test
  void enumFieldMapsToString() throws Exception {
    Enum color =
        Enum.builder()
            .name("Color")
            .constants(
                List.of(
                    Enum.EnumConstant.builder().name("RED").number(1).build(),
                    Enum.EnumConstant.builder().name("GREEN").number(2).build()))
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

    JsonNode doc = tree(pf, root, null);

    assertEquals("string", rootField(doc, "color").get("type").asString());
    assertEquals(
        1,
        doc.get("types").size(),
        "only the unknown-fields entry record: enums contribute no type definitions");
  }

  @Test
  void wktFieldsInlineTheV1Fragments() throws Exception {
    Message root =
        message(
            "Sample",
            "p",
            field("at", 1, "google.protobuf.Timestamp"),
            field("for", 2, "google.protobuf.Duration"),
            field("note", 3, "google.protobuf.StringValue"));

    JsonNode doc = tree(file("a.proto", "p", root), root, null);

    assertEquals(
        "long",
        rootField(doc, "at").get("type").get(1).get("type").asString(),
        "Timestamp fragment's non-null branch is a long with the timestamp-micros logical type");
    JsonNode duration = rootField(doc, "for").get("type");
    assertEquals("record", duration.get(1).get("type").asString());
    assertEquals(2, duration.get(1).get("fields").size());
    assertTrue(rootField(doc, "note").get("type").isArray());
    assertEquals("null", rootField(doc, "note").get("type").get(0).asString());
    assertEquals("string", rootField(doc, "note").get("type").get(1).asString());
    assertEquals(
        2,
        doc.get("types").size(),
        "the reachable WKT named type (Duration) + the unknown-fields entry record");
    assertEquals("RecordbufUnknownField", doc.get("types").get(1).get("name").asString());
  }

  @Test
  void repeatedScalarsAreArraysAndRepeatedMessagesAreArraysOfNames() throws Exception {
    Message card = message("Card", "p", field("number", 1, "string"));
    Message root =
        message(
            "Sample", "p", repeatedField("tags", 1, "string"), repeatedField("cards", 2, "p.Card"));

    JsonNode doc = tree(file("a.proto", "p", root, card), root, null);

    assertEquals("array", rootField(doc, "tags").get("type").get("type").asString());
    assertEquals("string", rootField(doc, "tags").get("type").get("items").asString());
    assertEquals("array", rootField(doc, "cards").get("type").get("type").asString());
    assertEquals("CardAvro", rootField(doc, "cards").get("type").get("items").asString());
  }

  @Test
  void stringKeyedMapsMapToAvroMaps() throws Exception {
    Message card = message("Card", "p", field("number", 1, "string"));
    Message root =
        message(
            "Sample",
            "p",
            mapField("sizes", "string", "int32"),
            mapField("cards", "string", "p.Card"));

    JsonNode doc = tree(file("a.proto", "p", root, card), root, null);

    assertEquals("map", rootField(doc, "sizes").get("type").get("type").asString());
    assertEquals("int", rootField(doc, "sizes").get("type").get("values").asString());
    assertEquals("map", rootField(doc, "cards").get("type").get("type").asString());
    assertEquals("CardAvro", rootField(doc, "cards").get("type").get("values").asString());
  }

  @Test
  void nonStringKeyedMapsMapToPairRecordArrays() throws Exception {
    Message root = message("Sample", "p", mapField("sizes", "int32", "int32"));

    JsonNode doc = tree(file("a.proto", "p", root), root, null);

    assertEquals("array", rootField(doc, "sizes").get("type").get("type").asString());
    assertEquals("SizesEntryAvro", rootField(doc, "sizes").get("type").get("items").asString());
    JsonNode types = doc.get("types");
    assertEquals(2, types.size(), "the entry record plus the unknown-fields entry");
    JsonNode pair = types.get(0);
    assertEquals("SizesEntryAvro", pair.get("name").asString());
    assertEquals("int", pair.get("fields").get(0).get("type").asString());
    assertEquals("int", pair.get("fields").get(1).get("type").asString());
  }

  @Test
  void oneofBecomesANullFirstUnionWithoutDuplicates() throws Exception {
    Message card = message("Card", "p", field("number", 1, "string"));
    Field textMember = field("text", 7, "string");
    Field cardMember = field("card", 8, "p.Card");
    Oneof choice =
        Oneof.builder()
            .name("choice")
            .iface(TypeRef.named("p", "Choice"))
            .descriptor(OneofDescriptorProto.newBuilder().setName("choice").build())
            .parentDescriptor(DescriptorProto.newBuilder().setName("Sample").build())
            .members(List.of(textMember, cardMember))
            .build();
    Message root =
        Message.builder()
            .name("Sample")
            .type(TypeRef.named("p", "Sample"))
            .oneofs(List.of(choice))
            .build();

    JsonNode doc = tree(file("a.proto", "p", root, card), root, null);

    JsonNode union = rootField(doc, "choice").get("type");
    assertTrue(union.isArray());
    assertEquals("null", union.get(0).asString(), "null first");
    assertEquals(3, union.size(), "null + the two members");
    assertEquals("RecordbufOneofValue", union.get(1).asString());
    assertEquals("CardAvro", union.get(2).asString());
  }

  @Test
  void wellKnownTypeOneofMembersRideTheWrapperWithTheirRecordBranches() throws Exception {
    Oneof when =
        Oneof.builder()
            .name("when")
            .iface(TypeRef.named("p", "When"))
            .descriptor(OneofDescriptorProto.newBuilder().setName("when").build())
            .parentDescriptor(DescriptorProto.newBuilder().setName("Sample").build())
            .members(
                List.of(
                    field("at", 1, "google.protobuf.Timestamp"),
                    field("span", 2, "google.protobuf.Duration"),
                    field("nothing", 3, "google.protobuf.Empty")))
            .build();
    Message root =
        Message.builder()
            .name("Sample")
            .type(TypeRef.named("p", "Sample"))
            .oneofs(List.of(when))
            .build();

    JsonNode doc = tree(file("a.proto", "p", root), root, null);

    // Every member rides the shared wrapper: the oneof is [null, wrapper].
    JsonNode union = rootField(doc, "when").get("type");
    assertEquals(2, union.size(), union.toString());
    assertEquals("RecordbufOneofValue", union.get(1).asString());
    // The wrapper's value union gains the record-shaped member values (the Timestamp is a long).
    JsonNode types = doc.get("types");
    JsonNode wrapper = types.get(typeNameIndex(types, "RecordbufOneofValue"));
    String value = wrapper.get("fields").get(1).get("type").toString();
    assertTrue(value.contains("\"bijnagte.recordbuf.avro.wkt.Duration\""), value);
    assertTrue(value.contains("\"bijnagte.recordbuf.avro.wkt.Empty\""), value);
    // And the document parses, the named branches defined before the wrapper references them.
    Parser parser = new Parser();
    for (JsonNode def : types) {
      parser.parse(MAPPER.writeValueAsString(def));
    }
    parser.parse(MAPPER.writeValueAsString(doc.get("message")));
  }

  @Test
  void everyRecordCarriesTheTrailingUnknownFields() throws Exception {
    Message card = message("Card", "p", field("number", 1, "string"));
    Message root = message("Sample", "p", field("t", 1, "string"), field("card", 2, "p.Card"));

    JsonNode doc = tree(file("a.proto", "p", root, card), root, null);

    JsonNode trailer =
        doc.get("message").get("fields").get(doc.get("message").get("fields").size() - 1);
    assertEquals("unknownFields", trailer.get("name").asString());
    assertEquals(
        "array", trailer.get("type").get("type").asString(), "the v1 trailer is a plain array");
    assertEquals("RecordbufUnknownField", trailer.get("type").get("items").asString());
  }

  @Test
  void theEntryRecordDeclaresNumberWireTypeAndValue() throws Exception {
    Message root = message("Sample", "p", field("t", 1, "string"));

    JsonNode doc = tree(file("a.proto", "p", root), root, null);

    JsonNode types = doc.get("types");
    JsonNode entry = types.get(types.size() - 1);
    assertEquals("RecordbufUnknownField", entry.get("name").asString());
    assertEquals("int", entry.get("fields").get(0).get("type").asString());
    assertEquals("string", entry.get("fields").get(1).get("type").asString());
    JsonNode value = entry.get("fields").get(2).get("type");
    assertTrue(value.isArray());
    assertEquals("null", value.get(0).asString());
    assertEquals("long", value.get(1).asString());
    assertEquals("bytes", value.get(2).asString());
  }

  @Test
  void crossFileImportsAppearInTypesWithTheirOwnNamespace() throws Exception {
    Message root = message("Sample", "a", field("thing", 1, "b.Thing"));
    FileTable table = tableOf(fdp("b.proto", "b", "Thing"));

    JsonNode doc = tree(file("a.proto", "a", root), root, table);

    assertEquals("a", doc.get("namespace").asString());
    int idx = typeNameIndex(doc.get("types"), "ThingAvro");
    assertTrue(idx >= 0, "the imported type appears in types");
    assertEquals("b", doc.get("types").get(idx).get("namespace").asString());
  }

  /** A {@code Holder} in package {@code a} whose oneof reaches {@code b.Far} through a table. */
  private static Message holderWithForeignOneofMember() {
    Oneof item =
        Oneof.builder()
            .name("item")
            .iface(TypeRef.named("a", "Item"))
            .descriptor(OneofDescriptorProto.newBuilder().setName("item").build())
            .parentDescriptor(DescriptorProto.newBuilder().setName("Holder").build())
            .members(List.of(field("label", 1, "string"), field("far", 2, "b.Far")))
            .build();
    return Message.builder()
        .name("Holder")
        .type(TypeRef.named("a", "Holder"))
        .oneofs(List.of(item))
        .build();
  }

  @Test
  void foreignRecordsReferenceTheirOwnNamespacesUnknownFieldEntry() throws Exception {
    Message root = holderWithForeignOneofMember();
    FileTable table = tableOf(fdp("b.proto", "b", "Far"));

    JsonNode doc = tree(file("a.proto", "a", root), root, table);

    // The document parses with the Avro parser: the foreign copy is what makes it resolve.
    Schema parsed = AvroBridge.parseDocument(doc);
    assertEquals("a.HolderAvro", parsed.getFullName());
    JsonNode types = doc.get("types");
    assertEquals(
        2,
        entryDefinitionCount(types),
        "the unknown-field entry is defined once in each namespace whose records use it");
    JsonNode far = types.get(typeNameIndex(types, "FarAvro"));
    assertEquals("b", far.get("namespace").asString());
    // A record refers to the copy in its own namespace by short name.
    assertEquals("RecordbufUnknownField", unknownFieldsItems(far));
    assertEquals("RecordbufUnknownField", unknownFieldsItems(doc.get("message")));
    assertEquals(
        "b.RecordbufUnknownField",
        parsed.getField("item").schema().getTypes().stream()
            .filter(branch -> branch.getName().equals("FarAvro"))
            .findFirst()
            .orElseThrow()
            .getField("unknownFields")
            .schema()
            .getElementType()
            .getFullName());
  }

  @Test
  void aSingleNamespaceDocumentDefinesEachSharedRecordOnce() throws Exception {
    Message root = message("Sample", "p", field("n", 1, "int32"));

    JsonNode doc = tree(file("a.proto", "p", root), root, null);

    assertEquals(1, entryDefinitionCount(doc.get("types")));
    assertEquals("RecordbufUnknownField", unknownFieldsItems(doc.get("message")));
  }

  private static FileDescriptorProto farFile() {
    return FileDescriptorProto.newBuilder()
        .setName("b.proto")
        .setPackage("b")
        .addMessageType(
            DescriptorProto.newBuilder()
                .setName("Far")
                .addField(
                    FieldDescriptorProto.newBuilder()
                        .setName("text")
                        .setNumber(1)
                        .setType(FieldDescriptorProto.Type.TYPE_STRING)
                        .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)))
        .build();
  }

  @Test
  void aForeignRecordHasTheSameSchemaFromEveryDocumentThatReachesIt() throws Exception {
    Message holder = holderWithForeignOneofMember();
    Message far = message("Far", "b", field("text", 1, "string"));

    JsonNode fromHolder = tree(file("a.proto", "a", holder), holder, tableOf(farFile()));
    JsonNode fromOwnFile = tree(file("b.proto", "b", far), far, null);

    JsonNode foreign =
        fromHolder.get("types").get(typeNameIndex(fromHolder.get("types"), "FarAvro"));
    assertEquals(fromOwnFile.get("message"), foreign);
    // Each document defines the shared entry once per namespace it reaches.
    assertEquals(1, entryDefinitionCount(fromOwnFile.get("types")));
    assertEquals(2, entryDefinitionCount(fromHolder.get("types")));
  }

  @Test
  void aForeignNamespaceThatNeedsTheOneofValueWrapperGetsItsOwnCopy() throws Exception {
    FileDescriptorProto thingFile =
        FileDescriptorProto.newBuilder()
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
    Message root = message("Sample", "a", field("thing", 1, "b.Thing"));

    JsonNode doc = tree(file("a.proto", "a", root), root, tableOf(thingFile));

    JsonNode types = doc.get("types");
    int wrapper = typeNameIndex(types, AvroRegistry.ONEOF_VALUE_ENTRY);
    assertTrue(wrapper >= 0, "the foreign namespace defines the wrapper its record rides");
    assertEquals("b", types.get(wrapper).get("namespace").asString());
    assertEquals(
        1,
        types
            .valueStream()
            .filter(t -> t.get("name").asString().equals("RecordbufOneofValue"))
            .count(),
        "the document namespace has no oneof of its own, so it defines none");
    assertEquals(
        "b.RecordbufOneofValue",
        AvroBridge.parseDocument(doc)
            .getField("thing")
            .schema()
            .getTypes()
            .get(1)
            .getField("pick")
            .schema()
            .getTypes()
            .get(1)
            .getFullName());
  }

  @Test
  void aOneofWithTwoCasesOfOneMessageGetsADedicatedWrapperAndTheOtherCasesKeepTheirBranch()
      throws Exception {
    Message part = message("Part", "a", field("name", 1, "string"));
    Oneof pair =
        Oneof.builder()
            .name("pair")
            .iface(TypeRef.named("a", "Pair"))
            .descriptor(OneofDescriptorProto.newBuilder().setName("pair").build())
            .parentDescriptor(DescriptorProto.newBuilder().setName("Duo").build())
            .members(
                List.of(
                    field("left", 1, "b.Far"),
                    field("solo", 2, "a.Part"),
                    field("right", 3, "b.Far"),
                    field("label", 4, "string")))
            .build();
    Message root =
        Message.builder().name("Duo").type(TypeRef.named("a", "Duo")).oneofs(List.of(pair)).build();

    JsonNode doc = tree(file("a.proto", "a", root, part), root, tableOf(farFile()));

    // One dedicated wrapper branch for the Far cases and the string case, Part's own record.
    assertEquals(
        "[\"null\",\"DuoPairValueAvro\",\"PartAvro\"]",
        rootField(doc, "pair").get("type").toString());
    JsonNode types = doc.get("types");
    assertEquals(-1, typeNameIndex(types, AvroRegistry.ONEOF_VALUE_ENTRY), "no shared wrapper");
    JsonNode wrapper = types.get(typeNameIndex(types, "DuoPairValueAvro"));
    assertEquals(
        "{\"type\":\"record\",\"name\":\"DuoPairValueAvro\","
            + "\"fields\":[{\"name\":\"tag\",\"type\":\"int\"},{\"name\":\"value\","
            + "\"type\":[\"null\",\"string\",\"int\",\"long\",\"double\",\"float\",\"boolean\","
            + "\"bytes\",\"b.FarAvro\"]}],\"namespace\":\"a\"}",
        wrapper.toString());
    AvroBridge.parseDocument(doc);
  }

  @Test
  void aSharedMessageOneofDoesNotWidenTheSharedWrapperOfItsNeighbours() throws Exception {
    Oneof pair =
        Oneof.builder()
            .name("pair")
            .iface(TypeRef.named("a", "Pair"))
            .descriptor(OneofDescriptorProto.newBuilder().setName("pair").build())
            .parentDescriptor(DescriptorProto.newBuilder().setName("Duo").build())
            .members(List.of(field("left", 1, "b.Far"), field("right", 2, "b.Far")))
            .build();
    Oneof plain =
        Oneof.builder()
            .name("plain")
            .iface(TypeRef.named("a", "Plain"))
            .descriptor(OneofDescriptorProto.newBuilder().setName("plain").build())
            .parentDescriptor(DescriptorProto.newBuilder().setName("Duo").build())
            .members(List.of(field("text", 3, "string")))
            .build();
    Message root =
        Message.builder()
            .name("Duo")
            .type(TypeRef.named("a", "Duo"))
            .oneofs(List.of(pair, plain))
            .build();

    JsonNode doc = tree(file("a.proto", "a", root), root, tableOf(farFile()));

    JsonNode types = doc.get("types");
    assertEquals(
        "[\"null\",\"string\",\"int\",\"long\",\"double\",\"float\",\"boolean\",\"bytes\"]",
        types
            .get(typeNameIndex(types, AvroRegistry.ONEOF_VALUE_ENTRY))
            .get("fields")
            .get(1)
            .get("type")
            .toString());
    assertEquals(
        "[\"null\",\"RecordbufOneofValue\"]", rootField(doc, "plain").get("type").toString());
  }

  private static int entryDefinitionCount(JsonNode types) {
    int count = 0;
    for (JsonNode type : types) {
      if (type.get("name").asString().equals(AvroRegistry.UNKNOWN_FIELDS_ENTRY)) {
        count++;
      }
    }
    return count;
  }

  /** The {@code items} reference of a record's trailing {@code unknownFields} array. */
  private static String unknownFieldsItems(JsonNode record) {
    for (JsonNode f : record.get("fields")) {
      if (f.get("name").asString().equals("unknownFields")) {
        return f.get("type").get("items").asString();
      }
    }
    throw new AssertionError("no unknownFields field in " + record.get("name"));
  }

  @Test
  void referencedTypesAreOrderedBeforeTheirReferrers() throws Exception {
    Message a = message("A", "p", field("b", 1, "p.B"));
    Message b = message("B", "p", field("x", 1, "int32"));
    Message root = message("Root", "p", field("a", 1, "p.A"));

    JsonNode doc = tree(file("a.proto", "p", root, a, b), root, null);

    int aIdx = typeNameIndex(doc.get("types"), "AAvro");
    int bIdx = typeNameIndex(doc.get("types"), "BAvro");
    assertTrue(aIdx >= 0 && bIdx >= 0);
    assertTrue(bIdx < aIdx, "B must precede A (Avro resolves names at parse time)");
  }

  @Test
  void dynamicWktFailsLoudAtBuild() throws Exception {
    Message root = message("Sample", "p", field("payload", 1, "google.protobuf.Any"));

    assertThrows(
        AvroUnsupportedException.class,
        () -> AvroSchemaGenerator.schema(file("a.proto", "p", root), root, null));
  }

  @Test
  void aMessageWithNoFieldsStillCarriesTheTrailerOnly() throws Exception {
    Message root = message("Empty", "p");

    JsonNode doc = tree(file("a.proto", "p", root), root, null);

    assertEquals(1, doc.get("message").get("fields").size());
    assertEquals("unknownFields", doc.get("message").get("fields").get(0).get("name").asString());
  }

  @Test
  void fullDocumentParsesWithTheAvroParser() throws Exception {
    // The bridge's exact flow: parse every types entry, then the message.
    Message color =
        Message.builder()
            .name("Color")
            .type(TypeRef.named("p", "Color"))
            .fields(List.of(field("hue", 1, "int32")))
            .build();
    Enum status =
        Enum.builder()
            .name("Status")
            .constants(List.of(Enum.EnumConstant.builder().name("ACTIVE").number(1).build()))
            .build();
    Message card =
        message("Card", "p", repeatedField("tags", 2, "string"), field("status", 3, "p.Status"));
    Message root =
        Message.builder()
            .name("Sample")
            .type(TypeRef.named("p", "Sample"))
            .fields(
                List.of(
                    field("title", 1, "string"),
                    field("card", 2, "p.Card"),
                    field("big", 3, "uint64"),
                    field("at", 4, "google.protobuf.Timestamp"),
                    field("pair", 5, "google.protobuf.Duration")))
            .nestedMessages(List.of(color))
            .nestedEnums(List.of(status))
            .build();
    ProtoFile pf =
        ProtoFile.builder()
            .fileName("a.proto")
            .protoPackage("p")
            .javaPackage("")
            .messages(List.of(root, card))
            .enums(List.of(status))
            .featureOptions(Map.of(Feature.AVRO, false))
            .build();

    JsonNode doc = tree(pf, root, null);

    Parser parser = new Parser();
    for (JsonNode def : doc.get("types")) {
      parser.parse(MAPPER.writeValueAsString(def));
    }
    Schema message = parser.parse(MAPPER.writeValueAsString(doc.get("message")));
    assertEquals("SampleAvro", message.getName());
    assertFalse(message.getFields().isEmpty());
  }

  @Test
  void jacksonOnDynamicWktFieldsMapToTheSharedEnvelope() throws Exception {
    Message root =
        message(
            "Sample",
            "p",
            field("value", 1, "google.protobuf.Value"),
            repeatedField("values", 2, "google.protobuf.Value"),
            field("payload", 3, "google.protobuf.Any"),
            field("at", 4, "google.protobuf.Timestamp"));
    ProtoFile pf =
        ProtoFile.builder()
            .fileName("a.proto")
            .protoPackage("p")
            .javaPackage("")
            .messages(List.of(root))
            .featureOptions(Map.of(Feature.AVRO, false))
            .jackson(true)
            .build();

    JsonNode doc = tree(pf, root, null);

    // The envelope is emitted once, as a shared carrier in the document namespace.
    JsonNode types = doc.get("types");
    int envelopes = 0;
    for (JsonNode t : types) {
      if (t.get("name").asString().equals(AvroRegistry.DYNAMIC_WKT_ENTRY)) {
        envelopes++;
        List<String> names = new ArrayList<>();
        t.get("fields").forEach(f -> names.add(f.get("name").asString()));
        assertEquals(List.of("format", "contentType", "payload"), names);
        assertEquals("p", t.get("namespace").asString());
      }
    }
    assertEquals(1, envelopes, "the envelope record is emitted exactly once");

    // Singular dynamic WKTs: a null-first union over the envelope.
    for (String name : List.of("value", "payload")) {
      JsonNode type = rootField(doc, name).get("type");
      assertEquals("null", type.get(0).asString(), name);
      assertEquals(AvroRegistry.DYNAMIC_WKT_ENTRY, type.get(1).asString(), name);
    }
    // Repeated: an array whose items are the same union.
    JsonNode values = rootField(doc, "values").get("type");
    assertEquals("array", values.get("type").asString());
    assertEquals(AvroRegistry.DYNAMIC_WKT_ENTRY, values.get("items").get(1).asString());
    // Structured WKTs keep their structural-twin mapping.
    assertFalse(
        rootField(doc, "at").get("type").toString().contains(AvroRegistry.DYNAMIC_WKT_ENTRY));

    // And the document is valid Avro, parsed in the bridge's order.
    Parser parser = new Parser();
    for (JsonNode def : types) {
      parser.parse(MAPPER.writeValueAsString(def));
    }
    Schema message = parser.parse(MAPPER.writeValueAsString(doc.get("message")));
    assertEquals("SampleAvro", message.getName());
  }

  @Test
  void jacksonOffDynamicWktStillFailsLoud() {
    Message root = message("Sample", "p", field("value", 1, "google.protobuf.Value"));

    assertThrows(
        AvroUnsupportedException.class, () -> tree(file("a.proto", "p", root), root, null));
  }

  @Test
  void selfRecursiveSingularReferenceIsANullableUnionAndTheRepeatedOneStaysAnArray()
      throws Exception {
    Message node =
        message(
            "Node",
            "p",
            field("label", 1, "string"),
            field("child", 2, "p.Node"),
            repeatedField("kids", 3, "p.Node"));

    JsonNode doc = tree(file("a.proto", "p", node), node, null);

    // The cycle-closing singular reference is null-first; the repeated one is finite as an array.
    JsonNode child = rootField(doc, "child").get("type");
    assertEquals(2, child.size(), child.toString());
    assertEquals("null", child.get(0).asString());
    assertEquals("NodeAvro", child.get(1).asString());
    assertEquals("array", rootField(doc, "kids").get("type").get("type").asString());
    assertEquals("NodeAvro", rootField(doc, "kids").get("type").get("items").asString());
  }

  @Test
  void mutualCycleReferencesAreNullableAndTheDocumentParsesInTheBridgeOrder() throws Exception {
    Message a = message("A", "p", field("n", 1, "int32"), field("b", 2, "p.B"));
    Message b = message("B", "p", field("s", 1, "string"), field("a", 2, "p.A"));
    // The root reaches the cycle but is not on it; every singular reference is null-first anyway.
    Message root = message("Node", "p", field("a", 1, "p.A"));

    JsonNode doc = tree(file("a.proto", "p", root, a, b), root, null);

    JsonNode types = doc.get("types");
    assertEquals("[\"null\",\"BAvro\"]", typeField(types, "AAvro", "b").toString());
    assertEquals("[\"null\",\"AAvro\"]", typeField(types, "BAvro", "a").toString());
    assertEquals("[\"null\",\"AAvro\"]", rootField(doc, "a").get("type").toString());
    // A and B are defined in list order, each referencing the other: the bridge's parse resolves
    // it.
    Schema parsed = AvroBridge.parseDocument(doc);
    assertEquals(Schema.Type.UNION, parsed.getField("a").schema().getType());
    Schema aRecord = parsed.getField("a").schema().getTypes().get(1);
    assertEquals(Schema.Type.UNION, aRecord.getField("b").schema().getType());
  }

  @Test
  void nestedTypeReferencingTheRootParsesWithTheRootDefinedLast() throws Exception {
    // Node -> A -> Node: both edges close the cycle, and A's reference to the root comes before the
    // root's definition in the document.
    Message root = message("Node", "p", field("a", 1, "p.A"));
    Message a = message("A", "p", field("back", 1, "p.Node"));

    JsonNode doc = tree(file("a.proto", "p", root, a), root, null);

    JsonNode types = doc.get("types");
    assertEquals("[\"null\",\"NodeAvro\"]", typeField(types, "AAvro", "back").toString());
    assertEquals("[\"null\",\"AAvro\"]", rootField(doc, "a").get("type").toString());
    Schema parsed = AvroBridge.parseDocument(doc);
    assertEquals("NodeAvro", parsed.getName());
    // Node.a is on the cycle too, so it is the null-first union; its record's back reference is
    // one.
    Schema aRecord = parsed.getField("a").schema().getTypes().get(1);
    assertEquals(Schema.Type.UNION, aRecord.getField("back").schema().getType());
  }

  @Test
  void nonRecursiveSingularReferenceIsANullFirstUnion() throws Exception {
    Message card = message("Card", "p", field("number", 1, "string"));
    Message root = message("Sample", "p", field("card", 1, "p.Card"));

    JsonNode doc = tree(file("a.proto", "p", root, card), root, null);

    assertEquals("[\"null\",\"CardAvro\"]", rootField(doc, "card").get("type").toString());
  }
}
