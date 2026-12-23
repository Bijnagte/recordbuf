package bijnagte.recordbuf.fixture.avro;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.avro.wrapper.RecordWrapper;
import bijnagte.recordbuf.fixture.all.EnumsAvro;
import bijnagte.recordbuf.fixture.all.RecordbufUnknownField;
import bijnagte.recordbuf.fixture.all.RepeatedWktsAvro;
import bijnagte.recordbuf.fixture.all.rec.Enums;
import bijnagte.recordbuf.fixture.all.rec.RepeatedWkts;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.apache.avro.Schema;
import org.apache.avro.SchemaCompatibility;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericDatumWriter;
import org.apache.avro.generic.GenericRecord;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.io.EncoderFactory;
import org.apache.avro.specific.SpecificData;
import org.apache.avro.specific.SpecificDatumReader;
import org.apache.avro.specific.SpecificRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A wrapper reads data written with a different but compatible writer schema, following Avro's
 * schema resolution (R3): a writer schema one field short, one field longer, and a field of a
 * narrower type. The writer's bytes are made generically under the changed schema and read by the
 * wrapper's own reader, on the custom-coder path and, in a second run of each, on {@code
 * SpecificData.get()}'s indexed path. The wrapper is {@code RepeatedWktsAvro}, whose fields are
 * arrays of nullable scalars.
 */
class AvroSchemaEvolutionTest {

  private static final Schema CURRENT = RepeatedWktsAvro.getClassSchema();

  @BeforeAll
  static void trustTheWrapper() {
    AvroTrust.trust(
        RepeatedWktsAvro.class.getName(),
        EnumsAvro.class.getName(),
        RecordbufUnknownField.class.getName(),
        "bijnagte.recordbuf.fixture.all.RecordbufDynamicWkt",
        "bijnagte.recordbuf.avro.wkt.Duration",
        "bijnagte.recordbuf.avro.wkt.Empty");
  }

  private static Schema writerSchema(String from, String to) {
    String json = CURRENT.toString();
    if (!json.contains(from)) {
      throw new IllegalStateException(from + " is not in the schema");
    }
    return new Schema.Parser().parse(json.replace(from, to));
  }

  private static byte[] write(Schema writer, GenericRecord datum) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    BinaryEncoder encoder = EncoderFactory.get().binaryEncoder(out, null);
    new GenericDatumWriter<GenericRecord>(writer).write(datum, encoder);
    encoder.flush();
    return out.toByteArray();
  }

  /** A datum of {@code writer} with every array empty, except as {@code fill} sets it. */
  private static GenericRecord datum(Schema writer) {
    GenericRecord datum = new GenericData.Record(writer);
    for (Schema.Field field : writer.getFields()) {
      if (field.schema().getType() == Schema.Type.ARRAY) {
        datum.put(field.name(), new ArrayList<>());
      }
    }
    return datum;
  }

  private static List<RepeatedWkts> readBothPaths(Schema writer, byte[] bytes) throws IOException {
    RepeatedWktsReader custom = new RepeatedWktsReader(new SpecificDatumReader<>(writer, CURRENT));
    RepeatedWktsReader indexed =
        new RepeatedWktsReader(new SpecificDatumReader<>(writer, CURRENT, SpecificData.get()));
    return List.of(custom.read(bytes), indexed.read(bytes));
  }

  /** Reads one wrapper from bytes with one datum reader. */
  private record RepeatedWktsReader(SpecificDatumReader<RepeatedWktsAvro> reader) {

    RepeatedWkts read(byte[] bytes) throws IOException {
      return reader.read(null, DecoderFactory.get().binaryDecoder(bytes, null)).record();
    }
  }

  @Test
  void anOlderWriterSchemaOneFieldShortDecodesTheMissingFieldAtItsDefault() throws IOException {
    // unknownFields has the default [], so a writer from before the field existed is compatible.
    Schema writer = withoutUnknownFields();
    GenericRecord datum = datum(writer);
    datum.put("texts", Arrays.asList("s", null));
    datum.put("i32s", Arrays.asList(1, 2));

    for (RepeatedWkts read : readBothPaths(writer, write(writer, datum))) {
      assertEquals(Arrays.asList("s", null), read.texts());
      assertEquals(Arrays.asList(1, 2), read.i32s());
      assertEquals(List.of(), read.unknownFields().fields());
    }
  }

  @Test
  void aNewerWriterSchemaWithAnExtraFieldDecodesAndSkipsIt() throws IOException {
    Schema writer = withExtraField();
    GenericRecord datum = datum(writer);
    datum.put("texts", Arrays.asList("s", null));
    datum.put("extra", 99);
    datum.put("bools", Arrays.asList(true, false));

    for (RepeatedWkts read : readBothPaths(writer, write(writer, datum))) {
      assertEquals(Arrays.asList("s", null), read.texts());
      assertEquals(Arrays.asList(true, false), read.bools());
    }
  }

  @Test
  void anIntWrittenWhereTheReaderHasALongPromotes() throws IOException {
    Schema writer =
        writerSchema(
            "{\"name\":\"i64s\",\"type\":{\"type\":\"array\",\"items\":[\"null\",\"long\"]}",
            "{\"name\":\"i64s\",\"type\":{\"type\":\"array\",\"items\":[\"null\",\"int\"]}");
    GenericRecord datum = datum(writer);
    datum.put("i64s", Arrays.asList(1, null, Integer.MAX_VALUE));

    for (RepeatedWkts read : readBothPaths(writer, write(writer, datum))) {
      assertEquals(Arrays.asList(1L, null, (long) Integer.MAX_VALUE), read.i64s());
    }
  }

  /**
   * Every message can gain any field: data from before it had one reads as the empty message. Only
   * a message with a {@code not_null} field cannot, and its schema says so with a missing default.
   */
  @Test
  void dataFromBeforeAnyFieldExistedReadsAsTheEmptyMessage() throws Exception {
    // The wrappers, and the records Avro generated beside them, such as map entries.
    AvroTrust.trust(avroClasses().stream().map(Class::getName).toArray(String[]::new));
    int read = 0;
    for (Class<?> wrapper : wrappers()) {
      Schema current = (Schema) wrapper.getMethod("getClassSchema").invoke(null);
      Schema empty =
          Schema.createRecord(current.getName(), null, current.getNamespace(), false, List.of());
      boolean compatible =
          SchemaCompatibility.checkReaderWriterCompatibility(current, empty).getType()
              == SchemaCompatibility.SchemaCompatibilityType.COMPATIBLE;
      assertEquals(
          current.getFields().stream().allMatch(Schema.Field::hasDefaultValue),
          compatible,
          wrapper.getName());
      if (!compatible) {
        continue;
      }
      Class<?> record =
          Arrays.stream(wrapper.getMethods())
              .filter(m -> m.getName().equals("of"))
              .findFirst()
              .orElseThrow()
              .getParameterTypes()[0];
      Object expected = record.getMethod("fromBytes", byte[].class).invoke(null, new byte[0]);
      for (SpecificDatumReader<RecordWrapper<?, ?>> reader :
          List.of(
              new SpecificDatumReader<RecordWrapper<?, ?>>(empty, current),
              new SpecificDatumReader<RecordWrapper<?, ?>>(empty, current, SpecificData.get()))) {
        RecordWrapper<?, ?> value =
            reader.read(null, DecoderFactory.get().binaryDecoder(new byte[0], null));
        assertEquals(expected, value.record(), wrapper.getName());
      }
      read++;
    }
    assertTrue(read > 40, "only " + read + " messages were read");
  }

  private static List<Class<?>> wrappers() throws Exception {
    return avroClasses().stream().filter(RecordWrapper.class::isAssignableFrom).toList();
  }

  /** The generated Avro classes of the fixtures' main protos. */
  private static List<Class<?>> avroClasses() throws Exception {
    Path root =
        Path.of(EnumsAvro.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    List<Class<?>> classes = new ArrayList<>();
    try (Stream<Path> files = Files.walk(root)) {
      for (Path file : files.filter(f -> f.toString().endsWith(".class")).sorted().toList()) {
        String name = root.relativize(file).toString().replace('\\', '/').replace('/', '.');
        if (name.contains("$") || name.endsWith("package-info.class")) {
          continue;
        }
        Class<?> type = Class.forName(name.substring(0, name.length() - ".class".length()));
        if (SpecificRecord.class.isAssignableFrom(type)) {
          classes.add(type);
        }
      }
    }
    return classes;
  }

  /**
   * The writer does not know the {@code kind} field, so its number is among the unknown fields, and
   * the reader fills the field with its default after reading those. The number must stay.
   */
  @Test
  void aFieldTheWriterDoesNotKnowKeepsItsNumberFromTheUnknownFields() throws IOException {
    byte[] message = {0x10, 99}; // kind: 99
    EnumsAvro known = EnumsAvro.of(Enums.fromBytes(message));
    Schema current = EnumsAvro.getClassSchema();
    List<Schema.Field> older =
        current.getFields().stream()
            .filter(field -> !field.name().equals("kind"))
            .map(field -> new Schema.Field(field, field.schema()))
            .toList();
    Schema writer = Schema.createRecord("EnumsAvro", null, current.getNamespace(), false, older);
    GenericRecord datum = new GenericData.Record(writer);
    older.forEach(
        field -> datum.put(field.name(), known.get(current.getField(field.name()).pos())));

    EnumsAvro read =
        new SpecificDatumReader<EnumsAvro>(writer, current)
            .read(null, DecoderFactory.get().binaryDecoder(write(writer, datum), null));

    assertArrayEquals(message, read.record().toByteArray());
  }

  private static Schema withoutUnknownFields() {
    List<Schema.Field> kept = new ArrayList<>();
    for (Schema.Field field : CURRENT.getFields()) {
      if (!field.name().equals("unknownFields")) {
        kept.add(new Schema.Field(field, field.schema()));
      }
    }
    return Schema.createRecord(
        CURRENT.getName(), CURRENT.getDoc(), CURRENT.getNamespace(), false, kept);
  }

  private static Schema withExtraField() {
    List<Schema.Field> fields = new ArrayList<>();
    for (Schema.Field field : CURRENT.getFields()) {
      if (field.name().equals("texts")) {
        fields.add(new Schema.Field("extra", Schema.create(Schema.Type.INT), null, 0));
      }
      fields.add(new Schema.Field(field, field.schema()));
    }
    return Schema.createRecord(
        CURRENT.getName(), CURRENT.getDoc(), CURRENT.getNamespace(), false, fields);
  }
}
