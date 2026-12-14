package bijnagte.recordbuf.fixture.avro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.string.RecordbufUnknownField;
import bijnagte.recordbuf.fixture.string.SampleAvro;
import bijnagte.recordbuf.fixture.string.rec.Sample;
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
 * instance. The wrapper is {@code string.SampleAvro}, over {@code Sample} with three string fields.
 */
class AvroApiIntegrationTest {

  @BeforeAll
  static void trustTheWrapper() {
    // The global validator is replaced per test class (see AvroInteropTest); add ours.
    ClassSecurityValidator.setGlobal(
        ClassSecurityValidator.composite(
            ClassSecurityValidator.getGlobal(),
            ClassSecurityValidator.builder()
                .add(SampleAvro.class)
                .add(RecordbufUnknownField.class)
                .build()));
  }

  private static Sample sample(String a, String b, String c) {
    return Sample.builder().a(a).b(b).c(c).build();
  }

  private static byte[] write(SpecificDatumWriter<SampleAvro> writer, Sample sample)
      throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    BinaryEncoder encoder = EncoderFactory.get().binaryEncoder(out, null);
    writer.write(SampleAvro.of(sample), encoder);
    encoder.flush();
    return out.toByteArray();
  }

  @Test
  void aDataFileOfThreeWrappersRoundTrips(@TempDir Path dir) throws IOException {
    File file = dir.resolve("samples.avro").toFile();
    List<Sample> written =
        List.of(sample("a1", "b1", "c1"), sample("", "b2", ""), sample("a3", "", "c3"));

    try (DataFileWriter<SampleAvro> writer =
        new DataFileWriter<>(new SpecificDatumWriter<>(SampleAvro.class))) {
      writer.create(SampleAvro.getClassSchema(), file);
      for (Sample sample : written) {
        writer.append(SampleAvro.of(sample));
      }
    }

    List<Sample> read = new ArrayList<>();
    try (DataFileReader<SampleAvro> reader =
        new DataFileReader<>(file, new SpecificDatumReader<>(SampleAvro.class))) {
      for (SampleAvro wrapper : reader) {
        read.add(wrapper.record());
      }
    }
    assertEquals(written, read);
  }

  @Test
  void theSerdeConstructionFromSchemasRoundTrips() throws IOException {
    Schema schema = SampleAvro.getClassSchema();
    Sample sample = sample("x", "y", "z");

    // How the Kafka Avro serdes build them: a writer from the schema, a reader from the writer
    // schema and the reader schema.
    SpecificDatumWriter<SampleAvro> writer = new SpecificDatumWriter<>(schema);
    SpecificDatumReader<SampleAvro> reader = new SpecificDatumReader<>(schema, schema);
    // Both take the wrapper's own model, so the serdes reach the custom coders with no setting.
    assertSame(new SampleAvro().getSpecificData(), writer.getSpecificData());
    assertSame(new SampleAvro().getSpecificData(), reader.getSpecificData());
    assertTrue(writer.getSpecificData().useCustomCoders());
    SampleAvro back =
        reader.read(null, DecoderFactory.get().binaryDecoder(write(writer, sample), null));

    assertEquals(sample, back.record());
  }

  @Test
  void theSpecificDataForTheSchemaIsTheWrappersModelWithCustomCodersOn() {
    SpecificData model = SpecificData.getForSchema(SampleAvro.getClassSchema());

    assertSame(new SampleAvro().getSpecificData(), model);
    assertTrue(model.useCustomCoders());
    assertNotNull(model.getClass(SampleAvro.getClassSchema()));
    assertEquals(SampleAvro.class, model.getClass(SampleAvro.getClassSchema()));
  }

  @Test
  void aReusedInstanceHoldsTheSecondRecordOnTheWrappersModel() throws IOException {
    assertReuseHoldsTheSecondRecord(
        new SpecificDatumReader<>(SampleAvro.getClassSchema(), SampleAvro.getClassSchema()));
  }

  @Test
  void aReusedInstanceHoldsTheSecondRecordOnTheDefaultSpecificData() throws IOException {
    assertReuseHoldsTheSecondRecord(
        new SpecificDatumReader<>(
            SampleAvro.getClassSchema(), SampleAvro.getClassSchema(), SpecificData.get()));
  }

  /** The second record has an empty field, so a stale value of the first would show. */
  private static void assertReuseHoldsTheSecondRecord(SpecificDatumReader<SampleAvro> reader)
      throws IOException {
    SpecificDatumWriter<SampleAvro> writer = new SpecificDatumWriter<>(SampleAvro.class);
    Sample first = sample("a1", "b1", "c1");
    Sample second = sample("a2", "", "c2");

    SampleAvro reused =
        reader.read(null, DecoderFactory.get().binaryDecoder(write(writer, first), null));
    assertEquals(first, reused.record());
    SampleAvro again =
        reader.read(reused, DecoderFactory.get().binaryDecoder(write(writer, second), null));

    assertSame(reused, again);
    assertEquals(second, again.record());
  }
}
