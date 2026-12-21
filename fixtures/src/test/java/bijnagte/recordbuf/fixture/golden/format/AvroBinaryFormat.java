package bijnagte.recordbuf.fixture.golden.format;

import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import java.lang.reflect.InvocationTargetException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import org.apache.avro.Schema;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.message.BinaryMessageDecoder;
import org.apache.avro.message.BinaryMessageEncoder;
import org.apache.avro.specific.SpecificData;

/**
 * The Avro binary encoding of a record, as {@code .avro.hex} goldens.
 *
 * <p>{@link #serialize} turns the record into its Avro specific record (see {@link AvroTypes}: the
 * generated {@code <Record>AvroConverter}, or the record's wrapper) and encodes it with the
 * specific record's own {@code toByteBuffer}; {@link #deserialize} decodes with its {@code
 * fromByteBuffer} and turns the result back into the record.
 *
 * <p>The encoding is Avro's <em>single-object</em> encoding: the two marker bytes {@code C3 01},
 * the 8-byte CRC-64-AVRO fingerprint of the writer schema, then the raw binary datum. It is the
 * encoding the former {@code avro/dyn-representative.avro} golden was written in, so that golden's
 * bytes were reused unchanged (now the {@code all-wkt/dynamics-struct-any} golden). The fingerprint
 * prefix makes a golden depend on the schema as well as the data, which is wanted here: a schema
 * change must show up as a golden change.
 *
 * <p>Avro writes a map in the iteration order of the value it is given, and the record's own maps
 * have no defined order. So {@link #serialize} first puts every map into key order ({@link
 * AvroTypes.Binding#fromRecordWithOrderedMaps}), which makes the bytes identical from run to run
 * for the same record value.
 *
 * <p>Avro refuses to read or write a specific class it does not trust, so both directions first
 * make sure the specific record and the classes its schema reaches are trusted ({@link
 * AvroTypes.Binding#ensureTrusted}); cases carry no trust setup of their own.
 *
 * <p>The format applies only to records that have a generated converter or a wrapper. It has two
 * variants over the same goldens, listed by {@link #variants}: the indexed path and the
 * reversed-writer decode (see {@link AvroPath}).
 */
public final class AvroBinaryFormat implements GoldenFormat.Binary {

  private static final int SINGLE_OBJECT_HEADER_LENGTH = 10;

  private final AvroPath path;

  /** Creates the format over the specific record's own coders. */
  public AvroBinaryFormat() {
    this(AvroPath.CUSTOM_CODERS);
  }

  private AvroBinaryFormat(AvroPath path) {
    this.path = path;
  }

  @Override
  public String extension() {
    return "avro.hex";
  }

  @Override
  public String label() {
    return path == AvroPath.CUSTOM_CODERS ? extension() : extension() + " " + path.label();
  }

  @Override
  public List<GoldenFormat> variants() {
    return path == AvroPath.CUSTOM_CODERS
        ? List.of(
            new AvroBinaryFormat(AvroPath.INDEXED), new AvroBinaryFormat(AvroPath.REVERSED_WRITER))
        : List.of();
  }

  @Override
  public boolean reverseOnly() {
    return path == AvroPath.REVERSED_WRITER;
  }

  @Override
  public Optional<String> notApplicableReason(Object record) {
    return AvroTypes.missingReason(record.getClass());
  }

  @Override
  public byte[] serialize(Object record) throws Exception {
    AvroTypes.Binding binding = AvroTypes.requireBinding(record.getClass());
    binding.ensureTrusted();
    Object specific = binding.fromRecordWithOrderedMaps(record);
    ByteBuffer encoded =
        switch (path) {
          case CUSTOM_CODERS -> toByteBuffer(binding, specific);
          case INDEXED ->
              new BinaryMessageEncoder<Object>(SpecificData.get(), binding.schema())
                  .encode(specific);
          case REVERSED_WRITER ->
              throw new UnsupportedOperationException("the reversed-writer path only decodes");
        };
    byte[] bytes = new byte[encoded.remaining()];
    encoded.get(bytes);
    return bytes;
  }

  @Override
  public Object deserialize(byte[] goldenBytes, Class<?> recordType) throws Exception {
    AvroTypes.Binding binding = AvroTypes.requireBinding(recordType);
    binding.ensureTrusted();
    Object specific =
        switch (path) {
          case CUSTOM_CODERS -> fromByteBuffer(binding, goldenBytes);
          case INDEXED ->
              new BinaryMessageDecoder<Object>(SpecificData.get(), binding.schema())
                  .decode(goldenBytes);
          case REVERSED_WRITER -> {
            Schema schema = binding.schema();
            yield ReversedWriter.read(
                schema,
                DecoderFactory.get()
                    .binaryDecoder(
                        goldenBytes,
                        SINGLE_OBJECT_HEADER_LENGTH,
                        goldenBytes.length - SINGLE_OBJECT_HEADER_LENGTH,
                        null));
          }
        };
    return binding.toRecord(specific);
  }

  private static ByteBuffer toByteBuffer(AvroTypes.Binding binding, Object specific)
      throws Exception {
    try {
      return (ByteBuffer) binding.specificType().getMethod("toByteBuffer").invoke(specific);
    } catch (InvocationTargetException e) {
      throw unwrap(e);
    }
  }

  private static Object fromByteBuffer(AvroTypes.Binding binding, byte[] bytes) throws Exception {
    try {
      return binding
          .specificType()
          .getMethod("fromByteBuffer", ByteBuffer.class)
          .invoke(null, ByteBuffer.wrap(bytes));
    } catch (InvocationTargetException e) {
      throw unwrap(e);
    }
  }

  private static Exception unwrap(InvocationTargetException e) {
    return e.getCause() instanceof Exception cause ? cause : e;
  }
}
