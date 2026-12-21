package bijnagte.recordbuf.fixture.avro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.all.ListsAvro;
import bijnagte.recordbuf.fixture.all.RecordbufUnknownField;
import bijnagte.recordbuf.fixture.all.rec.Lists;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.avro.Schema;
import org.apache.avro.file.DataFileReader;
import org.apache.avro.file.DataFileWriter;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.io.EncoderFactory;
import org.apache.avro.specific.SpecificData;
import org.apache.avro.specific.SpecificDatumReader;
import org.apache.avro.specific.SpecificDatumWriter;
import org.apache.avro.util.ClassSecurityValidator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The Avro APIs a user reaches a wrapper through, other than the golden formats: container files,
 * the datum writer and reader a serde builds from schemas, and a datum reader that reuses its
 * instance. The wrapper is {@code all.ListsAvro}, over {@code Lists} with a repeated string field.
 */
class AvroApiIntegrationTest {

  @BeforeAll
  static void trustTheWrapper() {
    // The global validator is replaced per test class (see AvroInteropTest); add ours.
    ClassSecurityValidator.setGlobal(
        ClassSecurityValidator.composite(
            ClassSecurityValidator.getGlobal(),
            ClassSecurityValidator.builder()
                .add(ListsAvro.class)
                .add(RecordbufUnknownField.class)
                .build()));
  }

  private static Lists sample(String a, String b, String c) {
    return Lists.builder().texts(List.of(a, b, c)).build();
  }

  private static byte[] write(SpecificDatumWriter<ListsAvro> writer, Lists sample)
      throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    BinaryEncoder encoder = EncoderFactory.get().binaryEncoder(out, null);
    writer.write(ListsAvro.of(sample), encoder);
    encoder.flush();
    return out.toByteArray();
  }

  @Test
  void aDataFileOfThreeWrappersRoundTrips(@TempDir Path dir) throws IOException {
    File file = dir.resolve("samples.avro").toFile();
    List<Lists> written =
        List.of(sample("a1", "b1", "c1"), sample("", "b2", ""), sample("a3", "", "c3"));

    try (DataFileWriter<ListsAvro> writer =
        new DataFileWriter<>(new SpecificDatumWriter<>(ListsAvro.class))) {
      writer.create(ListsAvro.getClassSchema(), file);
      for (Lists sample : written) {
        writer.append(ListsAvro.of(sample));
      }
    }

    List<Lists> read = new ArrayList<>();
    try (DataFileReader<ListsAvro> reader =
        new DataFileReader<>(file, new SpecificDatumReader<>(ListsAvro.class))) {
      for (ListsAvro wrapper : reader) {
        read.add(wrapper.record());
      }
    }
    assertEquals(written, read);
  }

  @Test
  void theSerdeConstructionFromSchemasRoundTrips() throws IOException {
    Schema schema = ListsAvro.getClassSchema();
    Lists sample = sample("x", "y", "z");

    // How the Kafka Avro serdes build them: a writer from the schema, a reader from the writer
    // schema and the reader schema.
    SpecificDatumWriter<ListsAvro> writer = new SpecificDatumWriter<>(schema);
    SpecificDatumReader<ListsAvro> reader = new SpecificDatumReader<>(schema, schema);
    // Both take the wrapper's own model, so the serdes reach the custom coders with no setting.
    assertSame(new ListsAvro().getSpecificData(), writer.getSpecificData());
    assertSame(new ListsAvro().getSpecificData(), reader.getSpecificData());
    assertTrue(writer.getSpecificData().useCustomCoders());
    ListsAvro back =
        reader.read(null, DecoderFactory.get().binaryDecoder(write(writer, sample), null));

    assertEquals(sample, back.record());
  }

  @Test
  void theSpecificDataForTheSchemaIsTheWrappersModelWithCustomCodersOn() {
    SpecificData model = SpecificData.getForSchema(ListsAvro.getClassSchema());

    assertSame(new ListsAvro().getSpecificData(), model);
    assertTrue(model.useCustomCoders());
    assertNotNull(model.getClass(ListsAvro.getClassSchema()));
    assertEquals(ListsAvro.class, model.getClass(ListsAvro.getClassSchema()));
  }

  @Test
  void aReusedInstanceHoldsTheSecondRecordOnTheWrappersModel() throws IOException {
    assertReuseHoldsTheSecondRecord(
        new SpecificDatumReader<>(ListsAvro.getClassSchema(), ListsAvro.getClassSchema()));
  }

  @Test
  void aReusedInstanceHoldsTheSecondRecordOnTheDefaultSpecificData() throws IOException {
    assertReuseHoldsTheSecondRecord(
        new SpecificDatumReader<>(
            ListsAvro.getClassSchema(), ListsAvro.getClassSchema(), SpecificData.get()));
  }

  /** The second record has an empty field, so a stale value of the first would show. */
  private static void assertReuseHoldsTheSecondRecord(SpecificDatumReader<ListsAvro> reader)
      throws IOException {
    SpecificDatumWriter<ListsAvro> writer = new SpecificDatumWriter<>(ListsAvro.class);
    Lists first = sample("a1", "b1", "c1");
    Lists second = sample("a2", "", "c2");

    ListsAvro reused =
        reader.read(null, DecoderFactory.get().binaryDecoder(write(writer, first), null));
    assertEquals(first, reused.record());
    ListsAvro again =
        reader.read(reused, DecoderFactory.get().binaryDecoder(write(writer, second), null));

    assertSame(reused, again);
    assertEquals(second, again.record());
  }
}
