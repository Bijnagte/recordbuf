package bijnagte.recordbuf.plugin.avro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.avro.WrapperHarness.Run;
import bijnagte.recordbuf.plugin.core.CodecTraits;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.apache.avro.Schema;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The structure of the wrapper output: how a wide message and a large schema are split, what an
 * out-of-range {@code put} does, which files each mode emits, and what native-image metadata the
 * wrapper mode asks for.
 */
class AvroWrapperStructureTest {

  /** The longest method body the JVM still compiles (HotSpot's {@code HugeMethodLimit}). */
  private static final int HUGE_METHOD_LIMIT = 8000;

  private static final String SMALL_PACKAGE = "wrapsmall";
  private static final String HUGE_PACKAGE = "wraphuge";
  private static final int HUGE_PARTS = 24;
  private static final int HUGE_FIELDS = 60;
  private static final int HUGE_NAME_LENGTH = 40;

  private static final String SMALL_PROTO =
      """
      message Pair { string a = 1; int32 b = 2; }
      message Solo { string name = 1; Pair pair = 2; }
      message Tagged { oneof pick { string s = 1; int32 n = 2; } }
      """;

  private static ProtoText.Parsed small;
  private static ProtoText.Parsed huge;
  private static Run wideRun;
  private static Run smallRun;
  private static Run hugeNativeRun;
  private static Run hugeWrapperRun;

  @BeforeAll
  static void generate() throws Exception {
    ProtoText.Parsed far =
        ProtoText.parse("far.proto", WrapperShapes.FAR_PACKAGE, WrapperShapes.farProto());
    ProtoText.Parsed shapes =
        ProtoText.parse("shapes.proto", WrapperShapes.PACKAGE, WrapperShapes.proto(), far);
    small = ProtoText.parse("small.proto", SMALL_PACKAGE, SMALL_PROTO);
    huge = ProtoText.parse("huge.proto", HUGE_PACKAGE, hugeProto());
    Map<String, String> packages = new HashMap<>();
    packages.put("Wide", WrapperShapes.PACKAGE);
    wideRun = WrapperHarness.run(false, true, List.of("Wide"), packages, far, shapes);
    smallRun = WrapperHarness.run(false, true, List.of("Pair", "Solo", "Tagged"), small);
    hugeNativeRun = WrapperHarness.run(true, true, List.of("Huge"), huge);
    hugeWrapperRun = WrapperHarness.run(false, true, List.of("Huge"), huge);
  }

  @AfterAll
  static void close() throws Exception {
    for (Run run : List.of(wideRun, smallRun, hugeNativeRun, hugeWrapperRun)) {
      run.close();
    }
  }

  /**
   * One root over {@code HUGE_PARTS} messages of {@code HUGE_FIELDS} long-named fields each. The
   * root's schema embeds every part, so its text passes the 65535-byte limit while no one record
   * (whose component names the JVM also keeps in one constant) comes near it.
   */
  private static String hugeProto() {
    StringBuilder text = new StringBuilder();
    for (int part = 0; part < HUGE_PARTS; part++) {
      text.append("message Part").append(part).append(" {\n");
      for (int i = 0; i < HUGE_FIELDS; i++) {
        text.append("  string f")
            .append(i)
            .append('_')
            .append("x".repeat(HUGE_NAME_LENGTH))
            .append(" = ")
            .append(i + 1)
            .append(";\n");
      }
      text.append("}\n");
    }
    text.append("message Huge {\n");
    for (int part = 0; part < HUGE_PARTS; part++) {
      text.append("  Part")
          .append(part)
          .append(" part")
          .append(part)
          .append(" = ")
          .append(part + 1);
      text.append(";\n");
    }
    return text.append("}\n").toString();
  }

  // ---- a message wider than CHUNK_SLOTS ----

  @Test
  void aWideMessageSplitsEveryLargeMethodIntoParts() {
    assertTrue(WrapperShapes.WIDE_FIELDS > CodecTraits.CHUNK_SLOTS);
    String source = Objects.requireNonNull(wideRun.sources().get("wrapfx/WideAvro.java"));
    int parts = (WrapperShapes.WIDE_FIELDS + CodecTraits.CHUNK_SLOTS - 1) / CodecTraits.CHUNK_SLOTS;
    assertTrue(parts > 1);
    for (String method :
        List.of("writePart", "readInOrderPart", "readAtPart", "getPart", "putPart")) {
      for (int part = 0; part < parts; part++) {
        assertTrue(source.contains(method + part + "("), method + part + " in the wrapper");
      }
    }
  }

  @Test
  void everyMethodOfAWideWrapperStaysUnderTheJitSizeLimit() throws Exception {
    ClassModel model =
        ClassFile.of()
            .parse(Files.readAllBytes(wideRun.classes().resolve("wrapfx/WideAvro.class")));
    int checked = 0;
    for (MethodModel method : model.methods()) {
      CodeAttribute code = method.findAttribute(Attributes.code()).orElse(null);
      if (code == null) {
        continue;
      }
      checked++;
      assertTrue(
          code.codeLength() < HUGE_METHOD_LIMIT,
          method.methodName().stringValue() + " is " + code.codeLength() + " bytes");
    }
    assertTrue(checked > 20, "the wrapper's methods were inspected: " + checked);
  }

  // ---- a schema past the class-file constant limit ----

  @Test
  void aSchemaPastTheConstantLimitIsSplitAndStillEqualsTheDocumentsRecordSchema() throws Exception {
    String avsc =
        Objects.requireNonNull(hugeWrapperRun.sources().get(HUGE_PACKAGE + "/HugeAvroSchema.avsc"));
    JsonNode document = new ObjectMapper().readTree(avsc);
    Schema expected = AvroBridge.parseDocument(document);
    assertTrue(
        expected.toString().getBytes(StandardCharsets.UTF_8).length > 65_535,
        "the schema must not fit one constant");

    Schema wrapper = new Schema.Parser().parse((String) hugeWrapperRun.call("Huge", "schema"));
    Schema nativeClass = new Schema.Parser().parse((String) hugeNativeRun.call("Huge", "schema"));

    assertEquals(expected, wrapper);
    assertEquals(nativeClass, wrapper);
  }

  // ---- put outside the schema ----

  @Test
  void putOutsideTheSchemaThrowsIndexOutOfBoundsForAWrapper() throws Exception {
    assertPutOutOfRange(smallRun, SMALL_PACKAGE + ".PairAvro");
  }

  @Test
  void putOutsideTheSchemaThrowsIndexOutOfBoundsForACarrier() throws Exception {
    assertPutOutOfRange(smallRun, SMALL_PACKAGE + ".RecordbufUnknownField");
  }

  private static void assertPutOutOfRange(Run run, String className) throws Exception {
    Class<?> type = run.loader().loadClass(className);
    Object instance = type.getConstructor().newInstance();
    for (int index : new int[] {-1, 99}) {
      InvocationTargetException thrown =
          assertThrows(
              InvocationTargetException.class,
              () -> type.getMethod("put", int.class, Object.class).invoke(instance, index, "x"),
              className + " put(" + index + ")");
      assertTrue(
          thrown.getCause() instanceof IndexOutOfBoundsException,
          className + " put(" + index + ") threw " + thrown.getCause());
    }
  }

  // ---- the mode decides the output ----

  @Test
  void wrapperModeEmitsAWrapperPerMessageAndCarriersAndNoConverters() {
    Map<String, String> files = WrapperHarness.generate(false, true, small);
    Set<String> names = files.keySet();

    for (String message : List.of("Pair", "Solo", "Tagged")) {
      assertTrue(names.contains(SMALL_PACKAGE + "/" + message + "Avro.java"), names.toString());
      assertTrue(
          names.contains(SMALL_PACKAGE + "/" + message + "AvroSchema.avsc"), names.toString());
    }
    assertTrue(names.contains(SMALL_PACKAGE + "/RecordbufUnknownField.java"), names.toString());
    assertTrue(names.contains(SMALL_PACKAGE + "/RecordbufOneofValue.java"), names.toString());
    assertTrue(
        names.stream().noneMatch(name -> name.endsWith("AvroConverter.java")), names.toString());
    // SpecificCompiler marks every class it writes.
    files.forEach((name, content) ->
        assertFalse(
            content.contains("@org.apache.avro.specific.AvroGenerated"),
            name + " came from SpecificCompiler"));
  }

  @Test
  void nativeModeEmitsConvertersAndSpecificCompilerClasses() {
    Map<String, String> files = WrapperHarness.generate(true, true, small);

    for (String message : List.of("Pair", "Solo", "Tagged")) {
      assertTrue(
          files.containsKey(SMALL_PACKAGE + "/rec/" + message + "AvroConverter.java"),
          files.keySet().toString());
      assertTrue(files.containsKey(SMALL_PACKAGE + "/" + message + "Avro.java"));
      // A wrapper and a specific class share the <Name>Avro.java file name: the specific class
      // is marked by SpecificCompiler and extends SpecificRecordBase, a wrapper does not.
      String specific =
          Objects.requireNonNull(files.get(SMALL_PACKAGE + "/" + message + "Avro.java"));
      assertTrue(
          specific.contains("@org.apache.avro.specific.AvroGenerated"), message + "Avro.java");
      assertTrue(specific.contains("SpecificRecordBase"), message + "Avro.java");
      assertFalse(specific.contains("Avro wrapper of the"), message + "Avro.java");
      assertFalse(specific.contains("RecordWrapper"), message + "Avro.java");
      String converter =
          Objects.requireNonNull(
              files.get(SMALL_PACKAGE + "/rec/" + message + "AvroConverter.java"));
      assertTrue(converter.contains("fromRecord("), message + "AvroConverter.java");
      assertTrue(converter.contains("toRecord("), message + "AvroConverter.java");
    }
  }

  @Test
  void wrapperModeKeepsTheSameAvscFilesAsNativeMode() {
    Map<String, String> wrapper = WrapperHarness.generate(false, true, small);
    Map<String, String> nativeMode = WrapperHarness.generate(true, true, small);

    Map<String, String> wrapperDocuments = avscFiles(wrapper);
    assertFalse(wrapperDocuments.isEmpty());
    assertEquals(avscFiles(nativeMode), wrapperDocuments);
  }

  private static Map<String, String> avscFiles(Map<String, String> files) {
    return files.entrySet().stream()
        .filter(entry -> entry.getKey().endsWith(".avsc"))
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  // ---- native-image hints ----

  @Test
  void wrapperModeNativeImageHintsNameEveryWrapperAndCarrier() throws Exception {
    Map<String, String> files = WrapperHarness.generate(false, true, "native_image=on", small);
    Set<String> classes = new TreeSet<>();
    for (String name : files.keySet()) {
      if (name.startsWith(SMALL_PACKAGE + "/")
          && name.indexOf('/', SMALL_PACKAGE.length() + 1) < 0
          && name.endsWith(".java")
          && !name.endsWith("package-info.java")) {
        classes.add(
            SMALL_PACKAGE + "." + name.substring(SMALL_PACKAGE.length() + 1, name.length() - 5));
      }
    }
    assertTrue(
        classes.containsAll(
            Set.of(
                SMALL_PACKAGE + ".PairAvro",
                SMALL_PACKAGE + ".SoloAvro",
                SMALL_PACKAGE + ".TaggedAvro",
                SMALL_PACKAGE + ".RecordbufUnknownField",
                SMALL_PACKAGE + ".RecordbufOneofValue")),
        classes.toString());

    String directory = "META-INF/native-image/recordbuf-generated/" + SMALL_PACKAGE + "/rec/small/";
    JsonNode metadata =
        new ObjectMapper()
            .readTree(Objects.requireNonNull(files.get(directory + "reachability-metadata.json")));
    Map<String, JsonNode> entries = new HashMap<>();
    for (JsonNode entry : metadata.get("reflection")) {
      entries.put(entry.get("type").asString(), entry);
    }
    for (String type : classes) {
      JsonNode entry = Objects.requireNonNull(entries.get(type), type + " in " + entries.keySet());
      assertTrue(entry.get("allDeclaredConstructors").asBoolean(), type);
      Set<String> fields = new TreeSet<>();
      entry.get("fields").forEach(field -> fields.add(field.get("name").asString()));
      assertTrue(fields.contains("MODEL$"), type + " registers " + fields);
    }

    String properties =
        Objects.requireNonNull(files.get(directory + "native-image.properties")).strip();
    assertTrue(properties.startsWith("Args = --initialize-at-run-time="), properties);
    Set<String> initialized =
        Set.of(properties.substring("Args = --initialize-at-run-time=".length()).split(","));
    assertTrue(initialized.containsAll(classes), initialized + " lacks some of " + classes);
  }
}
