package bijnagte.recordbuf.plugin.avro;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.avro.WrapperHarness.Run;
import bijnagte.recordbuf.plugin.avro.WrapperShapes.Sample;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericDatumReader;
import org.apache.avro.generic.GenericDatumWriter;
import org.apache.avro.generic.GenericRecord;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.io.EncoderFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * For every shape, the wrapper writes the very bytes native mode writes (Avro binary, Avro JSON and
 * single-object encoding), through its custom coders and through the indexed {@code get}, and reads
 * them back into an equal record through both paths, with a reused instance and with a writer
 * schema whose fields are in another order.
 */
class AvroWrapperEquivalenceTest {

  private static ProtoText.Parsed shapes;
  private static ProtoText.Parsed wkt;
  private static ProtoText.Parsed dynamic;
  private static Run nativeRun;
  private static Run wrapperRun;
  private static Run nativeUnlogicalRun;
  private static Run wrapperUnlogicalRun;

  @BeforeAll
  static void generate() throws Exception {
    ProtoText.Parsed far =
        ProtoText.parse("far.proto", WrapperShapes.FAR_PACKAGE, WrapperShapes.farProto());
    shapes = ProtoText.parse("shapes.proto", WrapperShapes.PACKAGE, WrapperShapes.proto(), far);
    wkt = ProtoText.parse("wkt.proto", WrapperShapes.WKT_PACKAGE, WrapperShapes.wktProto());
    dynamic =
        ProtoText.parse(
            "dynamic.proto", WrapperShapes.DYNAMIC_PACKAGE, WrapperShapes.dynamicProto());
    List<String> roots = WrapperShapes.roots();
    Map<String, String> packages = new HashMap<>();
    roots.forEach(root -> packages.put(root, WrapperShapes.packageOf(root)));
    nativeRun = WrapperHarness.run(true, true, roots, packages, far, shapes, wkt, dynamic);
    wrapperRun = WrapperHarness.run(false, true, roots, packages, far, shapes, wkt, dynamic);
    nativeUnlogicalRun =
        WrapperHarness.run(true, false, List.of("Formats"), packages, far, shapes, wkt, dynamic);
    wrapperUnlogicalRun =
        WrapperHarness.run(false, false, List.of("Formats"), packages, far, shapes, wkt, dynamic);
  }

  @AfterAll
  static void close() throws Exception {
    for (Run run : List.of(nativeRun, wrapperRun, nativeUnlogicalRun, wrapperUnlogicalRun)) {
      run.close();
    }
  }

  static Stream<Sample> samples() {
    return WrapperShapes.samples().stream();
  }

  static Stream<Sample> formatSamples() {
    return samples().filter(sample -> sample.root().equals("Formats"));
  }

  @ParameterizedTest
  @MethodSource("samples")
  void theWrapperWritesAndReadsWhatNativeModeDoes(Sample sample) throws Exception {
    assertEquivalent(nativeRun, wrapperRun, sample);
  }

  @ParameterizedTest
  @MethodSource("formatSamples")
  void formatFieldsAreStringsWhenLogicalTypesAreOff(Sample sample) throws Exception {
    assertEquivalent(nativeUnlogicalRun, wrapperUnlogicalRun, sample);
  }

  @Test
  void unknownFieldsSurviveTheWrapper() throws Exception {
    byte[] proto =
        WrapperHarness.withUnknownVarint(
            WrapperHarness.proto(shapes, "Unknowns", "known: \"k\""), 99, 300);
    assertSameBytes(nativeRun, wrapperRun, "Unknowns", proto);
    assertDecodes(
        wrapperRun, "wrapper ", "Unknowns", proto, wrapperRun.bytes("Unknowns", "binary", proto));
  }

  private static byte[] samplesProto(Sample sample) {
    ProtoText.Parsed file =
        switch (WrapperShapes.packageOf(sample.root())) {
          case WrapperShapes.WKT_PACKAGE -> wkt;
          case WrapperShapes.DYNAMIC_PACKAGE -> dynamic;
          default -> shapes;
        };
    return WrapperHarness.proto(file, sample.root(), sample.text());
  }

  private static void assertEquivalent(Run nat, Run wrap, Sample sample) throws Exception {
    String root = sample.root();
    byte[] proto = samplesProto(sample);
    assertEquals(nat.call(root, "schema"), wrap.call(root, "schema"), "the class schema");
    assertSameBytes(nat, wrap, root, proto);
    byte[] binary = nat.bytes(root, "binary", proto);
    // The first datum read into a reused instance is the richest sample of the root.
    byte[] first =
        nat.bytes(
            root,
            "binary",
            samplesProto(
                WrapperShapes.samples().stream()
                    .filter(candidate -> candidate.root().equals(root))
                    .findFirst()
                    .orElseThrow()));
    for (Run run : List.of(nat, wrap)) {
      String label = run == nat ? "native " : "wrapper ";
      if (sample.exact()) {
        assertDecodes(run, label, root, proto, binary);
        assertTrue(
            run.flag(root, "decodesReused", first, binary, proto), label + "reused: " + sample);
        assertTrue(
            run.flag(root, "decodesReusedIndexed", first, binary, proto),
            label + "reused indexed: " + sample);
      }
    }
    // Whatever the record is not, the wrapper reads the very record native mode reads.
    for (boolean indexed : new boolean[] {false, true}) {
      assertEquals(
          nat.call(root, "decodedString", binary, proto, false),
          wrap.call(root, "decodedString", binary, proto, indexed),
          "decoded record, indexed: " + indexed);
    }
    if (sample.reorder() && sample.exact()) {
      assertDecodesWithReorderedWriter(wrap, sample, proto, binary);
    }
  }

  private static void assertSameBytes(Run nat, Run wrap, String root, byte[] proto) {
    byte[] binary = nat.bytes(root, "binary", proto);
    assertArrayEquals(binary, wrap.bytes(root, "binary", proto), "custom-coder binary");
    assertArrayEquals(binary, wrap.bytes(root, "binaryIndexed", proto), "indexed binary");
    byte[] json = nat.bytes(root, "json", proto);
    assertEquals(text(json), text(wrap.bytes(root, "json", proto)), "custom-coder json");
    assertEquals(text(json), text(wrap.bytes(root, "jsonIndexed", proto)), "indexed json");
    assertArrayEquals(
        nat.bytes(root, "single", proto), wrap.bytes(root, "single", proto), "single object");
  }

  private static void assertDecodes(
      Run run, String label, String root, byte[] proto, byte[] binary) {
    assertTrue(
        run.flag(root, "decodes", binary, proto),
        label + "binary" + explain(run, root, binary, proto, false));
    assertTrue(
        run.flag(root, "decodesIndexed", binary, proto),
        label + "binary indexed" + explain(run, root, binary, proto, true));
    byte[] json = run.bytes(root, "json", proto);
    assertTrue(run.flag(root, "decodesJson", json, proto), label + "json");
    assertTrue(run.flag(root, "decodesJsonIndexed", json, proto), label + "json indexed");
    assertTrue(
        run.flag(root, "decodesSingle", run.bytes(root, "single", proto), proto), label + "single");
  }

  private static String explain(
      Run run, String root, byte[] binary, byte[] proto, boolean indexed) {
    return "\n  decoded:  "
        + run.call(root, "decodedString", binary, proto, indexed)
        + "\n  original: "
        + run.call(root, "originalString", proto);
  }

  /** The wrapper reads data whose writer schema lists the record's fields in reverse order. */
  private static void assertDecodesWithReorderedWriter(
      Run wrap, Sample sample, byte[] proto, byte[] binary) throws Exception {
    String root = sample.root();
    Schema schema = new Schema.Parser().parse((String) wrap.call(root, "schema"));
    List<Schema.Field> reversed = new ArrayList<>();
    for (Schema.Field field : schema.getFields()) {
      reversed.add(0, new Schema.Field(field, field.schema()));
    }
    Schema writer =
        Schema.createRecord(
            schema.getName(), schema.getDoc(), schema.getNamespace(), false, reversed);
    GenericRecord datum =
        new GenericDatumReader<GenericRecord>(schema)
            .read(null, DecoderFactory.get().binaryDecoder(binary, null));
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    BinaryEncoder out = EncoderFactory.get().binaryEncoder(bytes, null);
    GenericRecord reordered = new org.apache.avro.generic.GenericData.Record(writer);
    for (Schema.Field field : schema.getFields()) {
      reordered.put(field.name(), datum.get(field.name()));
    }
    new GenericDatumWriter<GenericRecord>(writer).write(reordered, out);
    out.flush();
    byte[] writerSchema = writer.toString().getBytes(StandardCharsets.UTF_8);
    assertTrue(
        wrap.flag(root, "decodesResolved", writerSchema, bytes.toByteArray(), proto),
        "reordered writer");
    assertTrue(
        wrap.flag(root, "decodesResolvedIndexed", writerSchema, bytes.toByteArray(), proto),
        "reordered writer indexed");
  }

  private static String text(byte[] bytes) {
    return new String(bytes, StandardCharsets.UTF_8);
  }
}
