package bijnagte.recordbuf.plugin.avro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.bridge.BridgeContext;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.InputTypes;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.model.Protos;
import bijnagte.recordbuf.plugin.model.RelationDescriptors;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.apache.avro.AvroTypeException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** {@link AvroBridge} tests: the normalization of Avro's generated specific-record source. */
class AvroBridgeTest {

  @Test
  void conversionCallsAreSortedIntoLexicographicOrder() {
    // The order Avro's hash-set iteration produced (scrambled, neither schema nor lexicographic).
    String source =
        """
        package example.avro;

        public class ExampleAvro extends org.apache.avro.specific.SpecificRecordBase {
          private static final SpecificData MODEL$ = new SpecificData();
          static {
            MODEL$.addLogicalTypeConversion(new org.apache.avro.data.TimeConversions.DateConversion());
            MODEL$.addLogicalTypeConversion(new org.apache.avro.Conversions.UUIDConversion());
            MODEL$.addLogicalTypeConversion(new org.apache.avro.data.TimeConversions.TimestampMicrosConversion());
          }
        }\
        """;
    String expected =
        """
        package example.avro;

        public class ExampleAvro extends org.apache.avro.specific.SpecificRecordBase {
          private static final SpecificData MODEL$ = new SpecificData();
          static {
            MODEL$.addLogicalTypeConversion(new org.apache.avro.Conversions.UUIDConversion());
            MODEL$.addLogicalTypeConversion(new org.apache.avro.data.TimeConversions.DateConversion());
            MODEL$.addLogicalTypeConversion(new org.apache.avro.data.TimeConversions.TimestampMicrosConversion());
          }
        }\
        """;
    assertEquals(expected, AvroBridge.stableConversionOrder(source));
  }

  @Test
  void sourceWithoutConversionsIsUnchanged() {
    String source =
        """
        package example.avro;

        public class Plain {
        }
        """;
    assertEquals(source, AvroBridge.stableConversionOrder(source));
  }

  @Test
  void sortingIsIdempotent() {
    String source =
        """
        static {
          MODEL$.addLogicalTypeConversion(new org.apache.avro.data.TimeConversions.DateConversion());
          MODEL$.addLogicalTypeConversion(new org.apache.avro.Conversions.UUIDConversion());
        }\
        """;
    String once = AvroBridge.stableConversionOrder(source);
    assertEquals(once, AvroBridge.stableConversionOrder(once));
  }

  // ---- whole-graph emission ----

  private static Field field(String name, int number, String typeUrl) {
    FieldShape.ElementShape shape =
        typeUrl.contains(".") ? FieldTestShapes.message(typeUrl) : FieldTestShapes.scalar(typeUrl);
    return Field.builder()
        .name(name)
        .javaName(name)
        .number(number)
        .label(FieldLabel.OPTIONAL)
        .shape(shape)
        .type(TypeRef.of(typeUrl))
        .jsonName(name)
        .build();
  }

  private static Message message(String name, String pkg, List<Field> fields, List<Oneof> oneofs) {
    return Message.builder()
        .name(name)
        .type(TypeRef.named(pkg, name))
        .fields(fields)
        .oneofs(oneofs)
        .build();
  }

  private static Oneof oneof(String name, String pkg, String parent, Field... members) {
    return Oneof.builder()
        .name(name)
        .iface(TypeRef.named(pkg, JavaNames.cap(name)))
        .descriptor(OneofDescriptorProto.newBuilder().setName(name).build())
        .parentDescriptor(DescriptorProto.newBuilder().setName(parent).build())
        .members(List.of(members))
        .build();
  }

  private static ProtoFile file(String fileName, String pkg, Message... messages) {
    return file(fileName, pkg, Map.of(Feature.AVRO, true), messages);
  }

  private static ProtoFile file(
      String fileName, String pkg, Map<Feature, Boolean> features, Message... messages) {
    return ProtoFile.builder()
        .fileName(fileName)
        .protoPackage(pkg)
        .javaPackage("")
        .messages(List.of(messages))
        .featureOptions(features)
        .build();
  }

  /** {@code b.Far}: one message with a oneof of a single string member. */
  private static FileDescriptorProto farFile() {
    return FileDescriptorProto.newBuilder()
        .setSyntax("proto3")
        .setName("b.proto")
        .setPackage("b")
        .addMessageType(
            DescriptorProto.newBuilder()
                .setName("Far")
                .addOneofDecl(OneofDescriptorProto.newBuilder().setName("pick"))
                .addField(
                    FieldDescriptorProto.newBuilder()
                        .setName("label")
                        .setNumber(1)
                        .setType(FieldDescriptorProto.Type.TYPE_STRING)
                        .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)
                        .setOneofIndex(0)))
        .build();
  }

  /** A context with {@code avro_mode=native}: the native mode these tests were written for. */
  private static BridgeContext context() {
    return contextWith(BridgeContext.parse("avro_mode=native"));
  }

  private static BridgeContext contextWith(BridgeContext empty) {
    FileTable table = new FileTable(empty.params().packageSuffix());
    table.addAll(List.of(farFile()));
    return new BridgeContext(
        empty.params(), table, Formatter.IDENTITY, InputTypes.none(), InputTypes.none());
  }

  private static ProtoFile holderFile() {
    Message holder = message("Holder", "a", List.of(field("far", 1, "b.Far")), List.of());
    return file("a.proto", "a", holder);
  }

  @Test
  void aGraphAcrossPackagesEmitsClassesAndConvertersForEveryPackage() {
    List<String> names =
        new AvroBridge()
            .emit(holderFile(), context()).stream()
                .map(CodeGeneratorResponse.File::getName)
                .toList();

    assertTrue(names.contains("a/HolderAvro.java"), names.toString());
    assertTrue(names.contains("b/FarAvro.java"), names.toString());
    assertTrue(names.contains("b/RecordbufUnknownField.java"), names.toString());
    assertTrue(names.contains("a/HolderAvroConverter.java"), names.toString());
    assertTrue(names.contains("a/RecordbufUnknownField.java"), names.toString());
    assertTrue(names.contains("b/FarAvroConverter.java"), names.toString());
  }

  @Test
  void wrapperModeNeverRunsTheSpecificGeneration() {
    AvroBridge bridge =
        new AvroBridge(avsc -> {
          throw new AssertionError("SpecificCompiler ran in wrapper mode");
        });
    BridgeContext wrapperMode = contextWith(BridgeContext.parse("avro_mode=direct"));

    Map<String, String> files = byName(bridge.emit(holderFile(), wrapperMode));

    assertWrapper(required(files, "a/HolderAvro.java"), "a/HolderAvro.java");
    assertWrapper(required(files, "b/FarAvro.java"), "b/FarAvro.java");
    assertTrue(files.containsKey("b/RecordbufUnknownField.java"), files.keySet().toString());
    assertTrue(
        files.keySet().stream().noneMatch(name -> name.endsWith("Converter.java")),
        files.keySet().toString());
  }

  @Test
  void nativeModeEmitsSpecificCompilerClassesAndConvertersAndNoWrappers() {
    // The SpecificCompiler triple per message: the specific class, its converter and its .avsc.
    // A wrapper and a specific class share the <Name>Avro.java file name, so the shapes are told
    // apart by content: SpecificCompiler marks its classes and extends SpecificRecordBase, while
    // a wrapper extends RecordWrapper and carries no such mark.
    Map<String, String> files = byName(new AvroBridge().emit(holderFile(), context()));

    assertSpecific(required(files, "a/HolderAvro.java"), "a/HolderAvro.java");
    assertSpecific(required(files, "b/FarAvro.java"), "b/FarAvro.java");
    assertSpecific(required(files, "b/RecordbufUnknownField.java"), "b/RecordbufUnknownField.java");
    for (String converter : List.of("a/HolderAvroConverter.java", "b/FarAvroConverter.java")) {
      String source = required(files, converter);
      assertTrue(source.contains("fromRecord("), converter);
      assertTrue(source.contains("toRecord("), converter);
      assertFalse(source.contains("Avro wrapper of the"), converter);
    }
    assertTrue(files.containsKey("a/HolderAvroSchema.avsc"), files.keySet().toString());
    // A reached (non-root) message's schema is named after its specific record, not its package.
    assertTrue(files.containsKey("a/FarAvroAvroSchema.avsc"), files.keySet().toString());
    files.forEach((name, content) -> {
      if (name.endsWith(".java") && !name.endsWith("Converter.java")) {
        assertFalse(content.contains("Avro wrapper of the"), name + " is a wrapper");
        assertFalse(content.contains("RecordWrapper"), name + " is a wrapper");
      }
    });
  }

  @Test
  void withNoAvroModeSettingGenerationEmitsWrappersAndNoConverters() {
    AvroBridge bridge =
        new AvroBridge(avsc -> {
          throw new AssertionError("SpecificCompiler ran with no avro_mode setting");
        });

    Map<String, String> files =
        byName(bridge.emit(holderFile(), contextWith(BridgeContext.empty())));

    assertWrapper(required(files, "a/HolderAvro.java"), "a/HolderAvro.java");
    assertWrapper(required(files, "b/FarAvro.java"), "b/FarAvro.java");
    assertTrue(
        files.keySet().stream().noneMatch(name -> name.endsWith("Converter.java")),
        files.keySet().toString());
  }

  private static Map<String, String> byName(List<CodeGeneratorResponse.File> files) {
    Map<String, String> out = new LinkedHashMap<>();
    for (CodeGeneratorResponse.File file : files) {
      out.put(file.getName(), file.getContent());
    }
    return out;
  }

  private static String required(Map<String, String> files, String name) {
    return Objects.requireNonNull(files.get(name), name + " in " + files.keySet());
  }

  private static void assertWrapper(String source, String name) {
    assertTrue(source.contains("Avro wrapper of the"), name + " is not a wrapper");
    assertTrue(source.contains("RecordWrapper"), name + " does not extend RecordWrapper");
    assertFalse(
        source.contains("@org.apache.avro.specific.AvroGenerated"),
        name + " came from SpecificCompiler");
    assertFalse(source.contains("SpecificRecordBase"), name + " is a specific record");
  }

  private static void assertSpecific(String source, String name) {
    assertTrue(
        source.contains("@org.apache.avro.specific.AvroGenerated"),
        name + " did not come from SpecificCompiler");
    assertTrue(source.contains("SpecificRecordBase"), name + " does not extend SpecificRecordBase");
    assertFalse(source.contains("Avro wrapper of the"), name + " is a wrapper");
    assertFalse(source.contains("RecordWrapper"), name + " is a wrapper");
  }

  @Test
  void aFailedSpecificGenerationFailsTheRunNamingTheFileAndMessage() {
    AvroBridge bridge =
        new AvroBridge(avsc -> {
          throw new IOException("compiler exploded");
        });

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> bridge.emit(holderFile(), context()));

    String text = Objects.requireNonNull(e.getMessage());
    assertTrue(text.contains("a.proto"), text);
    assertTrue(text.contains("Holder"), text);
    assertTrue(text.contains("compiler exploded"), text);
  }

  @Test
  void aFieldNamedLikeAnAccessorOfTheSpecificClassFailsNamingFileMessageAndField() {
    AvroBridge bridge = new AvroBridge(avsc -> List.of());
    Message holder =
        message("Holder", "a", List.of(field("unknown_fields", 1, "string")), List.of());

    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () -> bridge.emit(file("a.proto", "a", holder), context()));

    String text = Objects.requireNonNull(e.getMessage());
    assertTrue(text.contains("a.proto: message Holder: \"unknown_fields\""), text);
  }

  @Test
  void aSchemaTheAvroParserRejectsFailsTheRunInsteadOfSkippingTheClasses() {
    AvroBridge bridge =
        new AvroBridge(avsc -> {
          throw new AvroTypeException("Undefined schema: a.Nothing");
        });

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> bridge.emit(holderFile(), context()));

    assertTrue(Objects.requireNonNull(e.getMessage()).contains("Undefined schema: a.Nothing"));
  }

  /** {@code b.Far}: one message with a {@code LocalDate} format field. */
  private static FileDescriptorProto farWithDayFile() {
    return FileDescriptorProto.newBuilder()
        .setSyntax("proto3")
        .setName("b.proto")
        .setPackage("b")
        .addMessageType(
            DescriptorProto.newBuilder()
                .setName("Far")
                .addField(
                    RelationDescriptors.withJavaType(
                        RelationDescriptors.stringField("day", 1), "java.time.LocalDate")))
        .build();
  }

  @Test
  void twoFilesThatReachATypeWithDifferentLogicalTypeSettingsFailTheRunWithARemedy() {
    FileTable table = new FileTable();
    table.addAll(List.of(farWithDayFile()));
    BridgeContext context =
        new BridgeContext(
            BridgeContext.parse("avro_mode=native").params(),
            table,
            Formatter.IDENTITY,
            InputTypes.none(),
            InputTypes.none());
    Message holder = message("Holder", "a", List.of(field("far", 1, "b.Far")), List.of());
    Message other = message("Other", "c", List.of(field("far", 1, "b.Far")), List.of());
    ProtoFile logical = file("a.proto", "a", holder);
    ProtoFile plain =
        file("c.proto", "c", Map.of(Feature.AVRO, true, Feature.AVRO_LOGICAL_TYPES, false), other);
    AvroBridge bridge = new AvroBridge();
    bridge.prepare(List.of(logical, plain), context);
    bridge.emit(logical, context);

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> bridge.emit(plain, context));

    String text = Objects.requireNonNull(e.getMessage());
    assertTrue(text.contains("b.FarAvro"), text);
    assertTrue(text.contains("a.proto"), text);
    assertTrue(text.contains("c.proto"), text);
    assertTrue(text.contains("RECORDBUF_AVRO_OFF"), text);
    assertTrue(text.contains("avro=off"), text);
  }

  @Test
  void preparedDocumentsDefineTheSharedOneofValueTheSameWayWhateverTheyReach() {
    // Both roots reach b.Far, whose oneof rides the shared wrapper in namespace b. The second
    // document also reaches a Duration oneof member, which would widen the wrapper's value union:
    // the prepared bridge gives both documents the wider union.
    Message holder = message("Holder", "a", List.of(field("far", 1, "b.Far")), List.of());
    Message other =
        message(
            "Other",
            "c",
            List.of(field("far", 1, "b.Far")),
            List.of(oneof("pick", "c", "Other", field("span", 2, "google.protobuf.Duration"))));
    ProtoFile first = file("a.proto", "a", holder);
    ProtoFile second = file("c.proto", "c", other);
    AvroBridge bridge = new AvroBridge();
    BridgeContext context = context();
    bridge.prepare(List.of(first, second), context);

    List<CodeGeneratorResponse.File> fromHolder = bridge.emit(first, context);
    List<CodeGeneratorResponse.File> fromOther = bridge.emit(second, context);

    JsonNode narrow = typeNamed(avsc(fromHolder, "a/HolderAvroSchema.avsc"), "RecordbufOneofValue");
    JsonNode wide = typeNamed(avsc(fromOther, "c/OtherAvroSchema.avsc"), "RecordbufOneofValue");
    assertEquals(narrow.get("fields"), wide.get("fields"));
    assertTrue(narrow.toString().contains("avro.wkt.Duration"), narrow.toString());
  }

  @Test
  void twoDocumentsThatDefineANameTheSameWayEmitCleanly() {
    Message holder = message("Holder", "a", List.of(field("far", 1, "b.Far")), List.of());
    Message again = message("Again", "a", List.of(field("far", 1, "b.Far")), List.of());
    AvroBridge bridge = new AvroBridge();
    BridgeContext context = context();

    bridge.emit(file("a.proto", "a", holder), context);

    assertFalse(bridge.emit(file("again.proto", "a", again), context).isEmpty());
  }

  private static FileDescriptorProto duoFile() {
    FieldDescriptorProto.Builder left =
        FieldDescriptorProto.newBuilder()
            .setName("left")
            .setNumber(1)
            .setType(FieldDescriptorProto.Type.TYPE_MESSAGE)
            .setTypeName(".b.Far")
            .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)
            .setOneofIndex(0);
    return FileDescriptorProto.newBuilder()
        .setSyntax("proto3")
        .setName("a.proto")
        .setPackage("a")
        .addMessageType(
            DescriptorProto.newBuilder()
                .setName("Duo")
                .addOneofDecl(OneofDescriptorProto.newBuilder().setName("pair"))
                .addField(left)
                .addField(left.clone().setName("right").setNumber(2)))
        .build();
  }

  private static FileDescriptorProto holderOfDuoFile() {
    return FileDescriptorProto.newBuilder()
        .setSyntax("proto3")
        .setName("c.proto")
        .setPackage("c")
        .addMessageType(
            DescriptorProto.newBuilder()
                .setName("Holder")
                .addField(
                    FieldDescriptorProto.newBuilder()
                        .setName("duo")
                        .setNumber(1)
                        .setType(FieldDescriptorProto.Type.TYPE_MESSAGE)
                        .setTypeName(".a.Duo")
                        .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)))
        .build();
  }

  private static JsonNode avsc(List<CodeGeneratorResponse.File> files, String name) {
    return new ObjectMapper()
        .readTree(
            files.stream()
                .filter(f -> f.getName().equals(name))
                .findFirst()
                .orElseThrow()
                .getContent());
  }

  private static JsonNode typeNamed(JsonNode document, String name) {
    for (JsonNode type : document.get("types")) {
      if (type.get("name").asString().equals(name)) {
        return type;
      }
    }
    throw new AssertionError("no type " + name + " in " + document);
  }

  @Test
  void aOneofWithTwoCasesOfOneMessageIsDefinedTheSameWayFromEveryRoot() {
    FileTable table = new FileTable();
    table.addAll(List.of(duoFile(), farFile(), holderOfDuoFile()));
    BridgeContext context =
        new BridgeContext(
            BridgeContext.parse("avro_mode=native").params(),
            table,
            Formatter.IDENTITY,
            InputTypes.none(),
            InputTypes.none());
    ProtoFile duo = Protos.load(table, "a", duoFile());
    ProtoFile holder = Protos.load(table, "c", holderOfDuoFile());
    AvroBridge bridge = new AvroBridge();

    List<CodeGeneratorResponse.File> fromDuo = bridge.emit(duo, context);
    // The second document reaches Duo through c.Holder: a different root, the same wrapper.
    List<CodeGeneratorResponse.File> fromHolder = bridge.emit(holder, context);

    JsonNode own = typeNamed(avsc(fromDuo, "a/DuoAvroSchema.avsc"), "DuoPairValueAvro");
    JsonNode reached = typeNamed(avsc(fromHolder, "c/HolderAvroSchema.avsc"), "DuoPairValueAvro");
    assertEquals(own, reached);
    assertTrue(own.toString().contains("\"b.FarAvro\""), own.toString());
  }

  @Test
  void specificClassesAreNullUnmarked() {
    String source =
        """
        package p;

        @org.apache.avro.specific.AvroGenerated
        public class A {}
        """;

    String marked = AvroBridge.nullUnmarked(source);

    assertTrue(
        marked.contains(
            """
            @org.jspecify.annotations.NullUnmarked
            @org.apache.avro.specific.AvroGenerated
            """),
        marked);
  }
}
