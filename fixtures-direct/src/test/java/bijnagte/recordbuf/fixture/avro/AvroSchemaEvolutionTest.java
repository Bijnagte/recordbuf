package bijnagte.recordbuf.fixture.avro;

import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.fixture.all.RecordbufUnknownField;
import bijnagte.recordbuf.fixture.all.RepeatedWktsAvro;
import bijnagte.recordbuf.fixture.all.rec.RepeatedWkts;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericDatumWriter;
import org.apache.avro.generic.GenericRecord;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.io.EncoderFactory;
import org.apache.avro.specific.SpecificData;
import org.apache.avro.specific.SpecificDatumReader;
import org.apache.avro.util.ClassSecurityValidator;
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
    ClassSecurityValidator.setGlobal(
        ClassSecurityValidator.composite(
            ClassSecurityValidator.getGlobal(),
            ClassSecurityValidator.builder()
                .add(RepeatedWktsAvro.class)
                .add(RecordbufUnknownField.class)
                .add("bijnagte.recordbuf.fixture.all.RecordbufDynamicWkt")
                .add("bijnagte.recordbuf.avro.wkt.Duration")
                .add("bijnagte.recordbuf.avro.wkt.Empty")
                .build()));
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
            "{\"name\":\"i64s\",\"type\":{\"type\":\"array\",\"items\":[\"null\",\"long\"]}}",
            "{\"name\":\"i64s\",\"type\":{\"type\":\"array\",\"items\":[\"null\",\"int\"]}}");
    GenericRecord datum = datum(writer);
    datum.put("i64s", Arrays.asList(1, null, Integer.MAX_VALUE));

    for (RepeatedWkts read : readBothPaths(writer, write(writer, datum))) {
      assertEquals(Arrays.asList(1L, null, (long) Integer.MAX_VALUE), read.i64s());
    }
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
