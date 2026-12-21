package bijnagte.recordbuf.fixture.all;

import bijnagte.recordbuf.fixture.all.rec.Dynamics;
import bijnagte.recordbuf.fixture.all.rec.RepeatedWkts;
import bijnagte.recordbuf.fixture.all.rec.Wkts;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.format.Proto3JsonFormat;
import bijnagte.recordbuf.fixture.golden.format.ReferenceMessages;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.json.DynamicWkt;
import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.FieldMask;
import com.google.protobuf.Any;
import com.google.protobuf.ByteString;
import com.google.protobuf.ListValue;
import com.google.protobuf.Message;
import com.google.protobuf.NullValue;
import com.google.protobuf.StringValue;
import com.google.protobuf.Struct;
import com.google.protobuf.Value;
import com.google.protobuf.util.JsonFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The golden cases of the all-cases well-known-type theme: {@link Wkts} (singular structured and
 * wrapper types), {@link RepeatedWkts} (repeated wrappers, structured and dynamic types) and {@link
 * Dynamics} (Struct, Value, ListValue and Any, singular and repeated). They replace the families
 * {@code wellknown}, {@code interopwkt}, {@code avrosingular}, {@code avrowrappers}, {@code
 * avrostructured}, {@code interopdynamic} and {@code jackson-dyn}, with the same values.
 */
public final class WktCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "all-wkt";

  private static final String PAYLOAD = "bijnagte.recordbuf.fixture.all.Payload";
  private static final JsonMapper NODES = new JsonMapper();

  /** A timestamp with whole microseconds, which Avro keeps. */
  public static final Instant AT = Instant.ofEpochSecond(1_763_614_896L, 789_000_000);

  /** A source whose proto3 JSON registry resolves the types the Any cases pack. */
  public WktCases() {
    super(
        new Proto3JsonFormat(
            JsonFormat.TypeRegistry.newBuilder()
                .add(ReferenceMessages.descriptor(PAYLOAD))
                .add(Struct.getDescriptor())
                .add(StringValue.getDescriptor())
                .build()));
  }

  @Override
  public List<GoldenCase> cases() {
    Wkts atWholeMicros = Wkts.builder().at(Instant.ofEpochSecond(1_700_000_000L)).build();
    return List.of(
        build(jacksonLossless(FAMILY, "wkts-populated", populated())),
        build(jacksonLossless(FAMILY, "wkts-all-default", Wkts.builder().build())),
        build(
            jacksonLossless(
                    FAMILY,
                    "wkts-timestamp-nanos",
                    Wkts.builder().at(Instant.ofEpochSecond(1_700_000_000L, 123)).build())
                .expectedAfterTrip(avroJson, atWholeMicros)
                .expectedAfterTrip(avroBinary, atWholeMicros)),
        build(
            jacksonLossless(
                FAMILY,
                "wkts-duration-fraction",
                Wkts.builder().span(Duration.ofMillis(3_600_500)).build())),
        build(
            jacksonLossless(
                FAMILY,
                "wkts-scalar-wrappers",
                Wkts.builder().i32(42).i64(7L).dbl(3.5d).flt(1.5f).flag(true).text("x").build())),
        build(
            jacksonLossless(
                FAMILY,
                "wkts-unsigned-wrappers",
                Wkts.builder().u32(2_000_000_000).u64(9_000_000_000L).build())),
        build(
            jacksonLossless(
                FAMILY,
                "wkts-bytes-wrapper",
                Wkts.builder().blob(Bytes.of(new byte[] {9, 8, 7})).build())),
        build(
            jacksonLossless(
                FAMILY,
                "wkts-wrappers-at-default",
                Wkts.builder()
                    .i32(0)
                    .i64(0L)
                    .dbl(0.0d)
                    .flt(0.0f)
                    .flag(false)
                    .text("")
                    .blob(Bytes.of(new byte[0]))
                    .u32(0)
                    .u64(0L)
                    .build())),
        build(
            jacksonLossless(
                FAMILY,
                "wkts-default-timestamp-element",
                Wkts.builder().whens(List.of(Instant.EPOCH, Instant.ofEpochSecond(1))).build())),
        build(
            jacksonLossless(
                FAMILY,
                "wkts-singular-mix",
                Wkts.builder()
                    .span(Duration.ofMillis(-1_500))
                    .blob(Bytes.of(new byte[] {0x00, (byte) 0xFF, 0x7F}))
                    .at(Instant.ofEpochSecond(1_700_000_000L, 123_456_000L))
                    .text("héllo 世界")
                    .build())),
        build(
            jacksonLossless(
                FAMILY,
                "wkts-sample",
                Wkts.builder()
                    .at(AT)
                    .span(Duration.ofMillis(-1500))
                    .mask(FieldMask.of("id", "user.display_name"))
                    .i32(7)
                    .i64(-8L)
                    .dbl(1.5)
                    .flt(2.5f)
                    .flag(false)
                    .text("t")
                    .blob(Bytes.of(new byte[] {9}))
                    .empty(Empty.INSTANCE)
                    .whens(List.of(Instant.EPOCH, AT))
                    .build())),
        build(jacksonLossless(FAMILY, "wkts-sparse", Wkts.builder().at(AT).build())),
        build(jacksonLossless(FAMILY, "repeated-populated", repeatedPopulated())),
        build(jacksonLossless(FAMILY, "repeated-structured", repeatedStructured())),
        build(jacksonLossless(FAMILY, "repeated-all-default", RepeatedWkts.builder().build())),
        build(
            jacksonLossless(
                FAMILY,
                "repeated-defaults",
                RepeatedWkts.builder()
                    .durations(List.of(Duration.ZERO, Duration.ofSeconds(1)))
                    .empties(List.of(Empty.INSTANCE, Empty.INSTANCE))
                    .build())),
        build(
            jacksonLossless(
                FAMILY,
                "repeated-empty-mask-element",
                RepeatedWkts.builder()
                    .masks(List.of(FieldMask.empty(), FieldMask.of("a")))
                    .build())),
        build(jacksonLossless(FAMILY, "dynamics-struct-any", dynamics(structAny()))),
        build(
            jacksonLossless(FAMILY, "dynamics-opaque-any", dynamics(opaqueAny()))
                .notApplicable(
                    proto3Json,
                    "an Any of a type outside the registry has no proto3 JSON form: JsonFormat"
                        + " cannot print it")),
        build(jacksonLossless(FAMILY, "dynamics-populated", dynamicsPopulated())),
        build(jacksonLossless(FAMILY, "dynamics-all-default", Dynamics.builder().build())));
  }

  /** Every singular field set to a distinct non-default value. */
  public static Wkts populated() {
    return Wkts.builder()
        .at(Instant.ofEpochSecond(1_700_000_000L))
        .span(Duration.ofHours(1))
        .mask(FieldMask.of(List.of("a.b", "c")))
        .i32(42)
        .i64(7L)
        .dbl(3.14d)
        .flt(2.5f)
        .flag(true)
        .text("hi")
        .blob(Bytes.of(new byte[] {1, 2, 3}))
        .empty(Empty.INSTANCE)
        .whens(List.of(Instant.ofEpochSecond(1), Instant.ofEpochSecond(2)))
        .build();
  }

  /** Every repeated wrapper, with the extremes and the non-ASCII text of the Avro cases. */
  public static RepeatedWkts repeatedPopulated() {
    return RepeatedWkts.builder()
        .bools(List.of(true, false, true))
        .i32s(List.of(42, -7, -1))
        .u32s(List.of(1, Integer.MAX_VALUE, 2_000_000_000))
        .i64s(List.of(7L, -9L, -9_000_000_000L))
        .u64s(List.of(1L, Long.MAX_VALUE, 9_000_000_000L))
        .flts(List.of(1.5f, -2.25f, 0.5f))
        .dbls(List.of(3.5d, -0.5d, 1.25d))
        .texts(List.of("héllo 世界", "x", "wrapped"))
        .blobs(
            List.of(
                Bytes.of(new byte[] {(byte) 0xC3, (byte) 0xA9, (byte) 0xFF}),
                Bytes.of(new byte[] {(byte) 0x80}),
                Bytes.of(new byte[] {9}),
                Bytes.of(new byte[] {0x7F, (byte) 0x80})))
        .build();
  }

  /** Repeated structured and dynamic types: durations, timestamps, masks, structs and anys. */
  public static RepeatedWkts repeatedStructured() {
    return RepeatedWkts.builder()
        .durations(List.of(Duration.ofMillis(1_500), Duration.ofMillis(-1_500)))
        .timestamps(
            List.of(
                Instant.ofEpochSecond(1_700_000_000L, 123_456_000L),
                Instant.ofEpochSecond(1L),
                Instant.ofEpochSecond(-1, 500_000_000)))
        .masks(List.of(FieldMask.of(List.of("a", "b.c")), FieldMask.of(List.of("x"))))
        .structs(
            List.of(
                DynamicWkt.struct(Struct.newBuilder().putFields("k", string("v")).build()),
                DynamicWkt.struct(Struct.newBuilder().putFields("n", number(1.5)).build())))
        .anys(
            List.of(
                DynamicWkt.any(Any.pack(StringValue.of("a"))),
                DynamicWkt.any(Any.pack(StringValue.of("b")))))
        .build();
  }

  /** An Any packing a Struct. */
  public static JsonNode structAny() {
    Struct struct =
        Struct.newBuilder().putFields("k", Value.newBuilder().setStringValue("v").build()).build();
    return DynamicWkt.any(Any.pack(struct));
  }

  /** An Any of a type nobody registered: its payload is kept as opaque bytes. */
  public static JsonNode opaqueAny() {
    return DynamicWkt.any(
        Any.newBuilder()
            .setTypeUrl("type.googleapis.com/com.example.Opaque")
            .setValue(ByteString.copyFrom(new byte[] {8, (byte) 150, 1}))
            .build());
  }

  /** A {@link Dynamics} holding {@code payload} and one value of every other singular kind. */
  public static Dynamics dynamics(JsonNode payload) {
    return Dynamics.builder()
        .name("d")
        .value(NODES.readTree("{\"k\":[1.5,\"x\",null]}"))
        .doc((ObjectNode) NODES.readTree("{\"a\":{\"b\":true}}"))
        .items((ArrayNode) NODES.readTree("[2.25]"))
        .payload(payload)
        .values(List.of(NODES.readTree("\"s\""), NODES.readTree("[]")))
        .build();
  }

  /** Every singular and repeated dynamic type, with every Value kind in the repeated one. */
  public static Dynamics dynamicsPopulated() {
    Struct struct =
        Struct.newBuilder()
            .putFields("name", string("recordbuf"))
            .putFields("nested", structValue(Struct.newBuilder().putFields("flag", bool(true))))
            .putFields(
                "items",
                listValue(ListValue.newBuilder().addValues(number(-0.25)).addValues(string("a"))))
            .putFields("count", number(2.5))
            .putFields("missing", nullValue())
            .build();
    return Dynamics.builder()
        .name("populated")
        .doc(DynamicWkt.struct(struct))
        .value(DynamicWkt.value(number(-0.5)))
        .items(
            DynamicWkt.list(
                ListValue.newBuilder().addValues(string("x")).addValues(number(3.5)).build()))
        .payload(DynamicWkt.any(Any.pack(payload("hello", 7))))
        .docs(
            List.of(
                DynamicWkt.struct(Struct.newBuilder().putFields("k", string("v")).build()),
                DynamicWkt.struct(Struct.newBuilder().putFields("n", number(1.5)).build())))
        .values(
            List.of(
                DynamicWkt.value(nullValue()),
                DynamicWkt.value(number(2.5)),
                DynamicWkt.value(string("s")),
                DynamicWkt.value(bool(false)),
                DynamicWkt.value(structValue(Struct.newBuilder().putFields("k", bool(true)))),
                DynamicWkt.value(listValue(ListValue.newBuilder().addValues(number(1.25))))))
        .lists(
            List.of(
                DynamicWkt.list(
                    ListValue.newBuilder()
                        .addValues(string("x"))
                        .addValues(number(3.5))
                        .addValues(nullValue())
                        .build()),
                DynamicWkt.list(
                    ListValue.newBuilder()
                        .addValues(bool(true))
                        .addValues(structValue(Struct.newBuilder().putFields("a", nullValue())))
                        .build())))
        .payloads(
            List.of(
                DynamicWkt.any(Any.pack(payload("a", 1))),
                DynamicWkt.any(Any.pack(payload("b", -2)))))
        .label("labelled")
        .build();
  }

  private static Message payload(String note, int n) {
    return ReferenceMessages.builder(PAYLOAD).set("note", note).set("n", n).build();
  }

  private static Value string(String value) {
    return Value.newBuilder().setStringValue(value).build();
  }

  private static Value number(double value) {
    return Value.newBuilder().setNumberValue(value).build();
  }

  private static Value bool(boolean value) {
    return Value.newBuilder().setBoolValue(value).build();
  }

  private static Value nullValue() {
    return Value.newBuilder().setNullValue(NullValue.NULL_VALUE).build();
  }

  private static Value structValue(Struct.Builder struct) {
    return Value.newBuilder().setStructValue(struct).build();
  }

  private static Value listValue(ListValue.Builder list) {
    return Value.newBuilder().setListValue(list).build();
  }
}
