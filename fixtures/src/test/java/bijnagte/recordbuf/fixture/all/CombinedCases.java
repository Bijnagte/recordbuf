package bijnagte.recordbuf.fixture.all;

import bijnagte.recordbuf.fixture.all.rec.Combined;
import bijnagte.recordbuf.fixture.all.rec.Part;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.runtime.Bytes;
import com.google.protobuf.CodedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The golden cases of the all-cases combined theme: {@link Combined}, one message with a field of
 * every family at once (plain int32, fixed64, string, bytes, packed repeated int32, a singular and
 * a repeated nested {@link Part}, a {@code map<string,int32>} and an {@code optional int32}), and
 * {@link Part} on its own. They replace the family {@code combined}, with the same values.
 *
 * <p>The unknown-field cases are records <em>decoded</em> from bytes that carry a field the schema
 * does not declare, appended after the known fields, so the record holds it in its carrier. The
 * unknown fields are wire-level only: the carrier is {@code @JsonIgnore}d and proto3 JSON does not
 * print unknown fields, so the Jackson and proto3 JSON goldens hold the known fields alone and
 * deserialize to the record with the carrier cleared.
 *
 * <p>protobuf-java keeps unknown fields in a {@code UnknownFieldSet} that serializes in ascending
 * field number, while the record re-emits them in wire order, so a descending pair cannot be
 * byte-identical with protobuf-java: {@code unknown-multiple-wire-order} declares protobuf binary
 * not applicable, and the wire-order check stays a structural test.
 */
public final class CombinedCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "all-combined";

  /** The field number of the unknown varint appended by the unknown-field cases. */
  public static final int UNKNOWN_VARINT_FIELD = 99;

  /** The value of the unknown varint appended by the unknown-field cases. */
  public static final long UNKNOWN_VARINT_VALUE = 123_456L;

  /** The field number of the unknown length-delimited field appended by the unknown cases. */
  public static final int UNKNOWN_LENGTH_FIELD = 98;

  /** The value of the unknown length-delimited field appended by the unknown-field cases. */
  public static final String UNKNOWN_LENGTH_VALUE = "future-data";

  private static final String UNKNOWN_FIELDS_NOT_SORTED =
      "protobuf-java re-serializes unknown fields in ascending field number, while the record"
          + " re-emits them in wire order (99 before 98 here), so the bytes cannot be identical";

  private static final String UNKNOWN_FIELDS_ORDER_DEPENDS_ON_MODE =
      "the record keeps unknown fields in wire order (99 before 98) in direct proto mode, but is"
          + " decoded through protobuf-java in native proto mode, which orders them by field"
          + " number, so the order the Avro form holds depends on the module";

  @Override
  public List<GoldenCase> cases() {
    Combined knownOnly = Combined.builder().i(42).build();
    Combined knownFxOnly = Combined.builder().fx(7).build();
    return List.of(
        build(jacksonLossless(FAMILY, "populated", populated())),
        build(jacksonLossless(FAMILY, "all-default", Combined.builder().build())),
        build(jacksonLossless(FAMILY, "part-alpha", Part.builder().id(123).name("alpha").build())),
        build(jacksonLossless(FAMILY, "no-unknown-fields", decode(knownBytes()))),
        build(unknownCase("unknown-varint", decode(withUnknownVarint(knownBytes())), knownOnly)),
        build(
            unknownCase(
                "unknown-length-delimited",
                decode(withUnknownLengthDelimited(knownFxBytes(), UNKNOWN_LENGTH_VALUE)),
                knownFxOnly)),
        build(multipleWireOrderCase(knownOnly)),
        build(
            unknownCase(
                "unknown-multiple-ascending",
                decode(withUnknownVarint(withUnknownLengthDelimited(knownBytes(), "second"), 1L)),
                knownOnly)));
  }

  /**
   * The two unknown fields in descending wire order. The record codec keeps them in that order, but
   * a record parsed by protobuf-java (native proto mode) has them in ascending field number, so the
   * order the Avro form holds depends on the module. Both Avro formats are not applicable; the
   * order itself is checked in {@code UnknownFieldWireOrderTest} (direct) and the carrier in both
   * Avro formats by {@code unknown-multiple-ascending}.
   */
  private GoldenCase.Builder multipleWireOrderCase(Combined knownOnly) {
    return unknownCase("unknown-multiple-wire-order", multipleWireOrder(), knownOnly)
        .notApplicable(protobufBinary, UNKNOWN_FIELDS_NOT_SORTED)
        .notApplicable(avroJson, UNKNOWN_FIELDS_ORDER_DEPENDS_ON_MODE)
        .notApplicable(avroBinary, UNKNOWN_FIELDS_ORDER_DEPENDS_ON_MODE);
  }

  /** A non-default, non-empty value for every field: the sample the combined tests shared. */
  public static Combined populated() {
    return Combined.builder()
        .i(42)
        .fx(1_000_000L)
        .s("héllo-世-🎉")
        // 0x7f and 0x80, plus 0xFF with the sign bit set: the raw framing is sign-independent.
        .b(Bytes.of(new byte[] {(byte) 0x7f, (byte) 0x80, -1}))
        .packed(List.of(1, -2, 0, 100))
        .nested(Part.builder().id(7).name("seven").build())
        .subs(
            List.of(
                Part.builder().id(1).name("one").build(), Part.builder().id(2).name("two").build()))
        .m(entries())
        .presence(7)
        .build();
  }

  /** The record codec's bytes of {@code Combined(i = 42)}: the known part of the unknown cases. */
  public static byte[] knownBytes() {
    return encode(Combined.builder().i(42).build());
  }

  /** The record codec's bytes of {@code Combined(fx = 7)}. */
  public static byte[] knownFxBytes() {
    return encode(Combined.builder().fx(7).build());
  }

  /** {@code prefix} followed by the unknown varint field {@link #UNKNOWN_VARINT_FIELD}. */
  public static byte[] withUnknownVarint(byte[] prefix) {
    return withUnknownVarint(prefix, UNKNOWN_VARINT_VALUE);
  }

  /** {@code prefix} followed by an unknown varint field with the given value. */
  public static byte[] withUnknownVarint(byte[] prefix, long value) {
    return append(prefix, out -> out.writeUInt64(UNKNOWN_VARINT_FIELD, value));
  }

  /** {@code prefix} followed by an unknown length-delimited field holding {@code value}. */
  public static byte[] withUnknownLengthDelimited(byte[] prefix, String value) {
    return append(prefix, out -> out.writeString(UNKNOWN_LENGTH_FIELD, value));
  }

  /** The bytes of {@code unknown-multiple-wire-order}: the 99 varint, then the 98 string. */
  public static byte[] multipleWireOrderBytes() {
    return withUnknownLengthDelimited(withUnknownVarint(knownBytes(), 1L), "second");
  }

  /** Decodes record codec bytes, which may carry unknown fields. */
  public static Combined decode(byte[] bytes) {
    try {
      return Wire.decode(Combined.class, bytes);
    } catch (Exception e) {
      throw new UncheckedIOException(new IOException(e));
    }
  }

  private static Combined multipleWireOrder() {
    return decode(multipleWireOrderBytes());
  }

  /**
   * A case whose record holds unknown fields: the Jackson and proto3 JSON goldens deserialize to
   * {@code withoutUnknowns}, the record with the carrier cleared.
   */
  private GoldenCase.Builder unknownCase(String name, Combined record, Combined withoutUnknowns) {
    return jacksonExpectedAfterTrip(FAMILY, name, record, withoutUnknowns)
        .expectedAfterTrip(proto3Json, withoutUnknowns);
  }

  private static byte[] encode(Combined record) {
    try {
      return Wire.encode(record);
    } catch (Exception e) {
      throw new UncheckedIOException(new IOException(e));
    }
  }

  /** Wire access that prefers the record codec and falls back to {@code Interop} in native mode. */
  private static final class Wire {
    private Wire() {}

    static byte[] encode(Combined record) throws Exception {
      try {
        return (byte[]) record.getClass().getMethod("toByteArray").invoke(record);
      } catch (NoSuchMethodException noCodec) {
        Object reference = interopOf(record.getClass()).getMethod("to", record.getClass()).invoke(null, record);
        return (byte[]) reference.getClass().getMethod("toByteArray").invoke(reference);
      }
    }

    static Combined decode(Class<?> recordType, byte[] bytes) throws Exception {
      try {
        return (Combined) recordType.getMethod("fromBytes", byte[].class).invoke(null, (Object) bytes);
      } catch (NoSuchMethodException noCodec) {
        Class<?> interop = interopOf(recordType);
        Class<?> reference = interop.getMethod("to", recordType).getReturnType();
        Object parsed = reference.getMethod("parseFrom", byte[].class).invoke(null, (Object) bytes);
        return (Combined) interop.getMethod("from", reference).invoke(null, parsed);
      }
    }

    private static Class<?> interopOf(Class<?> recordType) throws Exception {
      return Arrays.stream(recordType.getDeclaredClasses())
          .filter(nested -> nested.getSimpleName().equals("Interop"))
          .findFirst()
          .orElseThrow(() -> new IllegalStateException(recordType.getName() + " has no Interop"));
    }
  }

  private interface FieldWriter {
    void write(CodedOutputStream out) throws IOException;
  }

  private static byte[] append(byte[] prefix, FieldWriter field) {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try {
      bytes.write(prefix);
      CodedOutputStream out = CodedOutputStream.newInstance(bytes);
      field.write(out);
      out.flush();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return bytes.toByteArray();
  }

  private static Map<String, Integer> entries() {
    Map<String, Integer> map = new LinkedHashMap<>();
    map.put("x", 1);
    map.put("z", -2);
    return map;
  }
}
