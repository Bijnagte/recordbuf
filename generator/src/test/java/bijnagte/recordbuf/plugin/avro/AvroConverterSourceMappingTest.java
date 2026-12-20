package bijnagte.recordbuf.plugin.avro;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AvroConverterSourceMappingTest {

  private static Field scalar(String name, String typeUrl) {
    TypeRef type =
        switch (typeUrl) {
          case "int32", "uint32", "sint32", "fixed32", "sfixed32" -> TypeRef.Primitive.INT;
          case "int64", "uint64", "sint64", "fixed64", "sfixed64" -> TypeRef.Primitive.LONG;
          case "float" -> TypeRef.Primitive.FLOAT;
          case "double" -> TypeRef.Primitive.DOUBLE;
          case "bool" -> TypeRef.Primitive.BOOLEAN;
          case "string" -> TypeRef.STRING;
          case "bytes" -> TypeRefs.BYTES;
          default -> TypeRef.OBJECT;
        };
    return Field.builder()
        .name(name)
        .javaName(name)
        .number(1)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.scalar(typeUrl))
        .type(type)
        .jsonName("jsonName")
        .build();
  }

  private static Field wktField(String name) {
    // Known WKTs are modeled by the loader as their native Java type, but the converter derives
    // field
    // handling from the WKT registry and the field token, not from f.type() — a placeholder type
    // suffices here.
    return Field.builder()
        .name(name)
        .javaName(name)
        .number(2)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.message("google.protobuf.Timestamp"))
        .type(TypeRef.OBJECT)
        .proto3Optional(true)
        .jsonName("jsonName")
        .build();
  }

  private static Field repeatedWktField(String name, String typeUrl) {
    return Field.builder()
        .name(name)
        .javaName(name)
        .number(3)
        .label(FieldLabel.REPEATED)
        .shape(FieldTestShapes.message(typeUrl))
        .type(TypeRefs.LIST.withGenerics(TypeRef.OBJECT))
        .proto3Optional(true)
        .jsonName("jsonName")
        .build();
  }

  private static AvroRegistry registryFor(Message m) {
    ProtoFile file =
        ProtoFile.builder()
            .fileName("sample.proto")
            .protoPackage("sample")
            .javaPackage("bijnagte.recordbuf.fixture")
            .messages(List.of(m))
            .featureOptions(Map.of(Feature.AVRO, true))
            .build();
    return AvroRegistry.build(file, m, null);
  }

  @Test
  void generatesConverterWithBothDirections() {
    Message m =
        Message.builder()
            .name("Sample")
            .type(TypeRef.named("bijnagte.recordbuf.fixture", "Sample"))
            .fields(List.of(scalar("a", "int32"), wktField("ts")))
            .build();

    String out =
        AvroConverterSourceMapping.generate(
            "Sample",
            "sample.proto",
            m,
            "SampleAvro",
            "bijnagte.recordbuf.fixture.rec",
            "bijnagte.recordbuf.fixture",
            registryFor(m),
            Formatter.IDENTITY);

    // Class name is XAvroConverter; specific record is XAvro; converter lives in .rec package.
    assertTrue(
        out.contains("public final class SampleAvroConverter"),
        "converter class named <protoRoot>AvroConverter (distinct from specific record SampleAvro)");
    assertTrue(
        out.contains("package bijnagte.recordbuf.fixture;"), "converter in the record package");
    assertTrue(
        out.contains("import bijnagte.recordbuf.fixture.rec.SampleAvro;"),
        "specific record imported from the Avro package");
    assertTrue(
        out.contains("import bijnagte.recordbuf.avro.UnknownFieldsAvro;"),
        "UnknownFieldsAvro imported");

    // toRecord: builder pattern + getters + the unknown-field carrier
    assertTrue(out.contains("public static Sample toRecord"), "toRecord direction emitted");
    assertTrue(out.contains("Sample.Builder b = Sample.builder()"), "builder used for toRecord");
    assertTrue(out.contains("s.getA("), "Avro getter used for scalar");
    assertTrue(
        out.contains("b.ts(s.getTs())"),
        "WKT field read directly from the Avro value (Timestamp resolves to Instant on both sides)");
    assertTrue(
        out.contains("b.unknownFields(UnknownFieldsAvro.fromAvro(s.getUnknownFields()))"),
        "carrier rebuilt from the entry records in toRecord");
    assertTrue(out.contains("return b.build()"), "build() called in toRecord");

    // fromRecord: no-arg ctor + setters
    assertTrue(out.contains("public static SampleAvro fromRecord"), "fromRecord direction emitted");
    assertTrue(out.contains("SampleAvro s = new SampleAvro()"), "no-arg ctor used");
    assertTrue(out.contains("s.setA(r.a())"), "scalar set directly");
    assertTrue(
        out.contains("s.setTs(r.ts())"),
        "WKT field set directly on the Avro record (Timestamp resolves to Instant on both sides)");
    assertTrue(
        out.contains(
            "s.setUnknownFields(UnknownFieldsAvro.toAvro(r.unknownFields(), RecordbufUnknownField::new))"),
        "the non-nullable carrier array is set from the captured fields");
  }

  @Test
  void converterJavadocHasTheGeneratedMarkerAndTheFormattedDescription() {
    Message m =
        Message.builder()
            .name("Sample")
            .type(TypeRef.named("bijnagte.recordbuf.fixture", "Sample"))
            .fields(List.of(scalar("a", "int32")))
            .build();

    String out =
        AvroConverterSourceMapping.generate(
            "Sample",
            "sample.proto",
            m,
            "SampleAvro",
            "bijnagte.recordbuf.fixture.rec",
            "bijnagte.recordbuf.fixture",
            registryFor(m),
            Formatter.IDENTITY);

    assertTrue(
        out.contains(
            " * Generated by recordbuf -- DO NOT EDIT.\n * Avro converter for the {@code Sample} type.\n"),
        "the converter's Javadoc is the marker plus its description with the message name"
            + " formatted in, not the bare class name: "
            + out);
    assertFalse(out.contains("%s"), "the description's placeholder is formatted");
  }

  @Test
  void bytesFieldUsesByteBufferConversion() {
    Field bytesField =
        Field.builder()
            .name("a")
            .javaName("a")
            .number(1)
            .label(FieldLabel.OPTIONAL)
            .shape(FieldTestShapes.scalar("bytes"))
            .type(TypeRefs.BYTES)
            .jsonName("jsonName")
            .build();
    Message m =
        Message.builder()
            .name("Sample")
            .type(TypeRef.named("bijnagte.recordbuf.fixture", "Sample"))
            .fields(List.of(bytesField))
            .build();

    String out =
        AvroConverterSourceMapping.generate(
            "Sample",
            "sample.proto",
            m,
            "SampleAvro",
            "bijnagte.recordbuf.fixture.rec",
            "bijnagte.recordbuf.fixture",
            registryFor(m),
            Formatter.IDENTITY);

    assertTrue(
        out.contains("ByteBuffer.wrap(r.a().toByteArray())"),
        "fromRecord wraps a record's Bytes' raw array in a ByteBuffer");
    assertTrue(
        out.contains("Bytes.of(Arrays.copyOf(s.getA().array()"),
        "toRecord wraps a ByteBuffer's raw array into a Bytes");
  }

  private static Field dynamicField(String name, int number, String typeUrl, FieldLabel label) {
    return Field.builder()
        .name(name)
        .javaName(name)
        .number(number)
        .label(label)
        .shape(FieldTestShapes.message(typeUrl))
        .type(TypeRef.OBJECT)
        .proto3Optional(true)
        .jsonName("jsonName")
        .build();
  }

  @Test
  void dynamicWktFieldsRoundTripThroughTheEnvelopeOnJacksonFiles() {
    Message m =
        Message.builder()
            .name("Sample")
            .type(TypeRef.named("bijnagte.recordbuf.fixture", "Sample"))
            .fields(
                List.of(
                    dynamicField("doc", 1, "google.protobuf.Struct", FieldLabel.OPTIONAL),
                    dynamicField("payload", 2, "google.protobuf.Any", FieldLabel.OPTIONAL),
                    dynamicField("values", 3, "google.protobuf.Value", FieldLabel.REPEATED)))
            .build();
    ProtoFile file =
        ProtoFile.builder()
            .fileName("sample.proto")
            .protoPackage("sample")
            .javaPackage("bijnagte.recordbuf.fixture")
            .messages(List.of(m))
            .featureOptions(Map.of(Feature.AVRO, true))
            .jackson(true)
            .build();

    String out =
        AvroConverterSourceMapping.generate(
            "Sample",
            "sample.proto",
            m,
            "SampleAvro",
            "bijnagte.recordbuf.fixture.rec",
            "bijnagte.recordbuf.fixture",
            AvroRegistry.build(file, m, null),
            Formatter.IDENTITY);

    // record -> specific: the envelope carries "json", the content type, and the node's JSON text.
    assertTrue(
        out.contains(
            "s.setDoc(r.doc() == null ? null : new RecordbufDynamicWkt(\"json\","
                + " DynamicWkt.contentType(\"google.protobuf.Struct\", r.doc()),"
                + " DynamicWkt.payload(r.doc()).jsonText()))"),
        out);
    // Any's content type comes from the facade too (its typeUrl, resolved at runtime).
    assertTrue(out.contains("DynamicWkt.contentType(\"google.protobuf.Any\", r.payload())"), out);
    // specific -> record: parsed back through JsonPayload, cast only when narrower than JsonNode.
    assertTrue(
        out.contains(
            "b.doc(s.getDoc() == null ? null : (ObjectNode)"
                + " DynamicWkt.node(JsonPayload.of(s.getDoc().getPayload().toString())))"),
        out);
    assertTrue(
        out.contains(
            "b.payload(s.getPayload() == null ? null :"
                + " DynamicWkt.node(JsonPayload.of(s.getPayload().getPayload().toString())))"),
        out);
    // Repeated fields map the same arm per element.
    assertTrue(out.contains("s.getValues().stream().map(v -> v == null ? null :"), out);
    assertTrue(out.contains("r.values().stream().map(v -> v == null ? null :"), out);
  }

  private static Field enumField(
      String name, int number, FieldLabel label, TypeRef.Named enumType) {
    return Field.builder()
        .name(name)
        .javaName(name)
        .number(number)
        .label(label)
        .shape(FieldTestShapes.enumOf("bijnagte.recordbuf.fixture.Sample.Kind"))
        .type(label == FieldLabel.REPEATED ? TypeRefs.LIST.withGenerics(enumType) : enumType)
        .jsonName("jsonName")
        .build();
  }

  @Test
  void nestedEnumConverterReferencesTheRecordEnumThroughItsEnclosingRecord() {
    // The record-side enum of a nested enum is Sample.Kind in the record package, not a Sample.rec
    // path: its converter refers to it through the enclosing record.
    TypeRef.Named record = TypeRef.named("bijnagte.recordbuf.fixture.rec", "Sample");
    TypeRef.Named kind = record.sub("Kind");
    Message m =
        Message.builder()
            .name("Sample")
            .type(record)
            .fields(
                List.of(
                    enumField("kind", 1, FieldLabel.OPTIONAL, kind),
                    enumField("kinds", 2, FieldLabel.REPEATED, kind)))
            .build();

    String out =
        AvroConverterSourceMapping.generate(
            "Sample",
            "sample.proto",
            m,
            "SampleAvro",
            "bijnagte.recordbuf.fixture",
            "bijnagte.recordbuf.fixture.rec",
            registryFor(m),
            Formatter.IDENTITY);

    assertTrue(out.contains("Arrays.stream(Sample.Kind.values())"), out);
    assertTrue(out.contains("c.name().contentEquals(s.getKind())"), out);
    assertTrue(out.contains("c.name().contentEquals(v)"), out);
    assertTrue(out.contains("r.kind() == null ? Arrays.stream(Sample.Kind.values())"), out);
    assertFalse(out.contains(".rec.Kind"), out);
  }

  @Test
  void repeatedWrapperWktsMapEachElementThroughTheSingularConversion() {
    // A repeated wrapper is an Avro array of a nullable element, so each element converts with the
    // wrapper's singular conversion: a CharSequence to a String, a ByteBuffer by its position.
    Message m =
        Message.builder()
            .name("Sample")
            .type(TypeRef.named("bijnagte.recordbuf.fixture", "Sample"))
            .fields(
                List.of(
                    repeatedWktField("strings", "google.protobuf.StringValue"),
                    repeatedWktField("blobs", "google.protobuf.BytesValue")))
            .build();

    String out =
        AvroConverterSourceMapping.generate(
            "Sample",
            "sample.proto",
            m,
            "SampleAvro",
            "bijnagte.recordbuf.fixture.rec",
            "bijnagte.recordbuf.fixture",
            registryFor(m),
            Formatter.IDENTITY);

    assertTrue(
        out.contains(
            "b.strings(s.getStrings().stream().map(v -> v == null ? null : v.toString()).toList())"),
        out);
    assertTrue(
        out.contains("s.setStrings(r.strings().stream().<CharSequence>map(v -> v).toList())"), out);
    assertTrue(out.contains("s.getBlobs().stream().map(v -> v == null ? null : Bytes.of("), out);
    assertTrue(out.contains("WktAvroBridge.bytes(v)"), out);
    assertFalse(out.contains(".array()"), out);
  }

  @Test
  void repeatedStructuredWktsMapEachElementThroughTheSingularConversion() {
    // A repeated Duration takes the floor pair both ways (non-negative nanos), a repeated FieldMask
    // and Empty map per element through the bridge and the empty record, and a repeated Timestamp
    // copies its list (its Avro element is already an Instant).
    Message m =
        Message.builder()
            .name("Sample")
            .type(TypeRef.named("bijnagte.recordbuf.fixture", "Sample"))
            .fields(
                List.of(
                    repeatedWktField("durations", "google.protobuf.Duration"),
                    repeatedWktField("timestamps", "google.protobuf.Timestamp"),
                    repeatedWktField("masks", "google.protobuf.FieldMask"),
                    repeatedWktField("empties", "google.protobuf.Empty")))
            .build();

    String out =
        AvroConverterSourceMapping.generate(
            "Sample",
            "sample.proto",
            m,
            "SampleAvro",
            "bijnagte.recordbuf.fixture.rec",
            "bijnagte.recordbuf.fixture",
            registryFor(m),
            Formatter.IDENTITY);

    assertTrue(
        out.contains(
            "s.getDurations().stream().map(v -> v == null ? null : java.time.Duration.ofSeconds("
                + "v.getSeconds(), v.getNanos() % 1_000_000_000L)).toList()"),
        out);
    assertTrue(
        out.contains("v == null ? null : new ") && out.contains("(v.toSeconds(), v.toNanosPart())"),
        out);
    assertTrue(out.contains("FieldMask.of(WktAvroBridge.fieldMaskFromAvro(v.toString()))"), out);
    assertTrue(out.contains("WktAvroBridge.fieldMaskToAvro(v.paths())"), out);
    assertTrue(out.contains("b.timestamps(s.getTimestamps().stream().toList())"), out);
    assertFalse(out.contains("b.timestamps(s.getTimestamps())"), out);
    assertTrue(out.contains("s.setTimestamps(r.timestamps())"), out);
    assertTrue(out.contains("b.empties(s.getEmpties().stream().map(v -> v == null ? null : "), out);
    assertFalse(out.contains("s.getDurations().getSeconds()"), out);
  }

  @Test
  void repeatedFieldMaskReadsAnAbsentElementBackAsTheEmptyMask() {
    // A null element (from data an older writer produced, which wrote an empty mask as null) gets
    // no constructor normalization, so the read-back maps it to the empty mask, not to null.
    Message m =
        Message.builder()
            .name("Sample")
            .type(TypeRef.named("bijnagte.recordbuf.fixture", "Sample"))
            .fields(List.of(repeatedWktField("masks", "google.protobuf.FieldMask")))
            .build();

    String out =
        AvroConverterSourceMapping.generate(
            "Sample",
            "sample.proto",
            m,
            "SampleAvro",
            "bijnagte.recordbuf.fixture.rec",
            "bijnagte.recordbuf.fixture",
            registryFor(m),
            Formatter.IDENTITY);

    assertTrue(
        out.contains(
            "b.masks(s.getMasks().stream().map(v -> v == null ? FieldMask.empty() : "
                + "FieldMask.of(WktAvroBridge.fieldMaskFromAvro(v.toString()))).toList())"),
        out);
  }

  @Test
  void repeatedScalarCopiesItsAvroListIntoAPlainList() {
    // A repeated scalar's Avro array is a GenericData.Array after a binary decode: the record gets
    // a plain List.copyOf of it, not the Avro list itself.
    Field ints =
        Field.builder()
            .name("ints")
            .javaName("ints")
            .number(4)
            .label(FieldLabel.REPEATED)
            .shape(FieldTestShapes.scalar("int32"))
            .type(TypeRefs.LIST.withGenerics(TypeRef.OBJECT))
            .jsonName("jsonName")
            .build();
    Message m =
        Message.builder()
            .name("Sample")
            .type(TypeRef.named("bijnagte.recordbuf.fixture", "Sample"))
            .fields(List.of(ints))
            .build();

    String out =
        AvroConverterSourceMapping.generate(
            "Sample",
            "sample.proto",
            m,
            "SampleAvro",
            "bijnagte.recordbuf.fixture.rec",
            "bijnagte.recordbuf.fixture",
            registryFor(m),
            Formatter.IDENTITY);

    assertTrue(out.contains("b.ints(List.copyOf(s.getInts()))"), out);
  }

  @Test
  void cycleClosingSingularReferenceIsNullCheckedInBothDirections() {
    Field child =
        Field.builder()
            .name("child")
            .javaName("child")
            .number(1)
            .label(FieldLabel.OPTIONAL)
            .shape(FieldTestShapes.message("p.Node"))
            .type(TypeRef.OBJECT)
            .jsonName("child")
            .build();
    Message node =
        Message.builder()
            .name("Node")
            .type(TypeRef.named("p", "Node"))
            .fields(List.of(child))
            .build();
    ProtoFile file =
        ProtoFile.builder()
            .fileName("a.proto")
            .protoPackage("p")
            .javaPackage("")
            .messages(List.of(node))
            .featureOptions(Map.of(Feature.AVRO, true))
            .build();
    AvroRegistry registry = AvroRegistry.build(file, node, null);

    String out =
        AvroConverterSourceMapping.generate(
            "Node", "a.proto", node, "NodeAvro", "p.rec", "p", registry, Formatter.IDENTITY);

    // An Avro null is the absent message, and an absent message is an Avro null.
    assertTrue(
        out.contains(
            "b.child(s.getChild() == null ? null : NodeAvroConverter.toRecord(s.getChild()))"),
        out);
    assertTrue(
        out.contains(
            "s.setChild(r.child() == null ? null : NodeAvroConverter.fromRecord(r.child()))"),
        out);
  }

  /** A message with a oneof of two cases that hold the same message of another package. */
  private static Message duo() {
    Field left = messageMember("left", 1, "other.Badge");
    Field right = messageMember("right", 2, "other.Badge");
    Oneof pair =
        Oneof.builder()
            .name("pair")
            .iface(TypeRef.named("bijnagte.recordbuf.fixture", "Duo").sub("Pair"))
            .descriptor(OneofDescriptorProto.newBuilder().setName("pair").build())
            .parentDescriptor(DescriptorProto.newBuilder().setName("Duo").build())
            .members(List.of(left, right))
            .build();
    return Message.builder()
        .name("Duo")
        .type(TypeRef.named("bijnagte.recordbuf.fixture", "Duo"))
        .oneofs(List.of(pair))
        .build();
  }

  private static Field messageMember(String name, int number, String typeUrl) {
    return Field.builder()
        .name(name)
        .javaName(name)
        .number(number)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.message(typeUrl))
        .type(TypeRef.named("other", "Badge"))
        .jsonName(name)
        .build();
  }

  private static String duoConverter() {
    Message duo = duo();
    FileTable table = new FileTable();
    table.addAll(
        List.of(
            FileDescriptorProto.newBuilder()
                .setName("other.proto")
                .setPackage("other")
                .addMessageType(DescriptorProto.newBuilder().setName("Badge"))
                .build()));
    ProtoFile file =
        ProtoFile.builder()
            .fileName("duo.proto")
            .protoPackage("sample")
            .javaPackage("bijnagte.recordbuf.fixture")
            .messages(List.of(duo))
            .featureOptions(Map.of(Feature.AVRO, true))
            .build();
    return AvroConverterSourceMapping.generate(
        "Duo",
        "duo.proto",
        duo,
        "DuoAvro",
        "sample",
        "bijnagte.recordbuf.fixture",
        AvroRegistry.build(file, duo, table),
        Formatter.IDENTITY);
  }

  @Test
  void aOneofOfTwoCasesOfOneMessageDispatchesOnTheDedicatedWrapperTag() {
    String out = duoConverter();

    // Decode: the tag picks the case, so each case keeps its own value record.
    assertTrue(out.contains("DuoPairValueAvro env = s.getPair()"), out);
    assertTrue(out.contains("env.getTag() == 1"), out);
    assertTrue(out.contains("env.getTag() == 2"), out);
    assertTrue(
        out.contains(
            "b.pair(new Duo.Pair.LeftValue(BadgeAvroConverter.toRecord((BadgeAvro) env.getValue())))"),
        out);
    assertTrue(
        out.contains(
            "b.pair(new Duo.Pair.RightValue(BadgeAvroConverter.toRecord((BadgeAvro) env.getValue())))"),
        out);
    // Encode: each case writes its own tag, never an instanceof test on a union branch.
    assertTrue(
        out.contains(
            "s.setPair(new DuoPairValueAvro(1, BadgeAvroConverter.fromRecord(w.value())))"),
        out);
    assertTrue(
        out.contains(
            "s.setPair(new DuoPairValueAvro(2, BadgeAvroConverter.fromRecord(w.value())))"),
        out);
    assertFalse(out.contains("instanceof BadgeAvro"), out);
    assertFalse(out.contains("RecordbufOneofValue"), out);
  }
}
