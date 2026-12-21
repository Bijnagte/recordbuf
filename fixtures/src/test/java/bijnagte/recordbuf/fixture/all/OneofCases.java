package bijnagte.recordbuf.fixture.all;

import bijnagte.recordbuf.fixture.all.rec.DigitOneof;
import bijnagte.recordbuf.fixture.all.rec.Happening;
import bijnagte.recordbuf.fixture.all.rec.Hue;
import bijnagte.recordbuf.fixture.all.rec.OneofInterleaved;
import bijnagte.recordbuf.fixture.all.rec.OneofInterleaved.O;
import bijnagte.recordbuf.fixture.all.rec.OneofInterleaved.P;
import bijnagte.recordbuf.fixture.all.rec.OneofWkt;
import bijnagte.recordbuf.fixture.all.rec.OneofWkt.V;
import bijnagte.recordbuf.fixture.all.rec.Part;
import bijnagte.recordbuf.fixture.all.rec.Selection;
import bijnagte.recordbuf.fixture.all.rec.SnakeOneof;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.json.DynamicWkt;
import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.FieldMask;
import com.google.protobuf.Struct;
import com.google.protobuf.Value;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * The golden cases of the all-cases oneof theme: {@link Selection} (scalar, identity message and
 * enum members), {@link SnakeOneof} (snake_case members of every kind), {@link OneofInterleaved}
 * (members numbered between regular fields), {@link OneofWkt} (well-known type members), {@link
 * DigitOneof} (a oneof named with a letter after a digit) and {@link Happening} (a {@code
 * json_oneof} discriminator override). They replace the families {@code oneof}, {@code oneofnames},
 * {@code avrooneof}, {@code oneoforder}, {@code oneofwkt}, {@code interoponeof} and the {@code
 * jackson-oneof} family, with the same values.
 */
public final class OneofCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "all-oneofs";

  private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

  @Override
  public List<GoldenCase> cases() {
    OneofWkt atWholeMicros = wkt(new V.AtValue(Instant.ofEpochSecond(1_763_614_896L, 0)));
    OneofWkt beforeEpochFloored = wkt(new V.AtValue(Instant.ofEpochSecond(-1, 999_999_000)));
    return List.of(
        build(
            jacksonLossless(
                FAMILY,
                "selection-name-hello",
                selection(new Selection.Choice.NameValue("hello")))),
        build(
            jacksonLossless(
                FAMILY, "selection-count-42", selection(new Selection.Choice.CountValue(42)))),
        build(jacksonLossless(FAMILY, "selection-color-green", selection(Hue.HUE_GREEN))),
        build(jacksonLossless(FAMILY, "selection-item-seven", selection(part(7, "seven")))),
        build(jacksonLossless(FAMILY, "selection-unset", Selection.builder().build())),
        build(
            jacksonLossless(
                FAMILY, "snake-uint32", snake(new SnakeOneof.OneofField.OneofUint32Value(42)))),
        build(
            jacksonLossless(
                FAMILY,
                "snake-nested-message",
                snake(SnakeOneof.SnakeMessage.builder().a(7).build()))),
        build(
            jacksonLossless(
                FAMILY,
                "snake-string",
                snake(new SnakeOneof.OneofField.OneofStringValue("hello")))),
        build(
            jacksonLossless(
                FAMILY,
                "snake-bytes",
                snake(new SnakeOneof.OneofField.OneofBytesValue(Bytes.of(new byte[] {1, 2, 3}))))),
        build(
            jacksonLossless(
                FAMILY, "snake-bool", snake(new SnakeOneof.OneofField.OneofBoolValue(true)))),
        build(
            jacksonLossless(
                FAMILY,
                "snake-uint64",
                snake(new SnakeOneof.OneofField.OneofUint64Value(5_000_000_000L)))),
        build(
            jacksonLossless(
                FAMILY, "snake-float", snake(new SnakeOneof.OneofField.OneofFloatValue(1.5f)))),
        build(
            jacksonLossless(
                FAMILY, "snake-double", snake(new SnakeOneof.OneofField.OneofDoubleValue(2.25)))),
        build(jacksonLossless(FAMILY, "snake-enum", snake(Hue.HUE_RED))),
        build(jacksonLossless(FAMILY, "snake-unset", SnakeOneof.builder().build())),
        build(
            jacksonLossless(
                FAMILY,
                "interleaved-s-and-blob",
                interleaved(
                    new O.SValue("x"), new P.BlobValue(Bytes.of(new byte[] {7})), 1, 5, "t"))),
        build(
            jacksonLossless(
                FAMILY,
                "interleaved-n-and-big",
                interleaved(new O.NValue(3), new P.BigValue(9L), 1, 5, "t", "u"))),
        build(
            jacksonLossless(
                FAMILY, "interleaved-big-zero-only", interleaved(null, new P.BigValue(0L), 0, 0))),
        build(
            jacksonLossless(
                FAMILY,
                "interleaved-empty-s-with-tail",
                interleaved(new O.SValue(""), null, 0, 0, "z"))),
        build(
            jacksonLossless(
                    FAMILY,
                    "wkt-at-nanos",
                    wkt(new V.AtValue(Instant.ofEpochSecond(1_763_614_896L, 789))))
                .expectedAfterTrip(avroJson, atWholeMicros)
                .expectedAfterTrip(avroBinary, atWholeMicros)),
        build(
            jacksonLossless(
                FAMILY,
                "wkt-at-micros",
                wkt(new V.AtValue(Instant.ofEpochSecond(1_763_614_896L, 789_000))))),
        build(jacksonLossless(FAMILY, "wkt-at-before-epoch-micros", beforeEpochFloored)),
        build(
            jacksonLossless(
                    FAMILY,
                    "wkt-at-before-epoch-nanos",
                    wkt(new V.AtValue(Instant.ofEpochSecond(-1, 999_999_999))))
                .expectedAfterTrip(avroJson, beforeEpochFloored)
                .expectedAfterTrip(avroBinary, beforeEpochFloored)),
        build(jacksonLossless(FAMILY, "wkt-at-epoch", wkt(new V.AtValue(Instant.EPOCH)))),
        build(jacksonLossless(FAMILY, "wkt-count-zero", wkt(new V.CountValue(0)))),
        build(jacksonLossless(FAMILY, "wkt-count-negative", wkt(new V.CountValue(-7)))),
        build(jacksonLossless(FAMILY, "wkt-blob-empty", wkt(new V.BlobValue(Bytes.empty())))),
        build(
            jacksonLossless(
                FAMILY,
                "wkt-blob-bytes",
                wkt(new V.BlobValue(Bytes.of(new byte[] {1, (byte) 0xff}))))),
        build(
            jacksonLossless(
                FAMILY, "wkt-value-string", wkt(new V.ValueValue(NODES.stringNode("s"))))),
        build(
            jacksonLossless(
                FAMILY,
                "wkt-value-object",
                wkt(new V.ValueValue(NODES.objectNode().put("k", "v"))))),
        build(
            jacksonLossless(
                FAMILY,
                "wkt-span-negative-fraction",
                wkt(new V.SpanValue(Duration.ofMillis(-1500))))),
        build(
            jacksonLossless(
                    FAMILY,
                    "wkt-span-max-seconds",
                    wkt(new V.SpanValue(Duration.ofSeconds(Long.MAX_VALUE, 999_999_999))))
                .notApplicable(
                    proto3Json,
                    "the duration is outside the range proto3 JSON allows (about 10,000 years), so"
                        + " protobuf-java's JsonFormat refuses to print it")),
        build(jacksonLossless(FAMILY, "wkt-nothing", wkt(new V.NothingValue(Empty.INSTANCE)))),
        build(
            jacksonLossless(
                FAMILY, "wkt-mask-paths", wkt(new V.MaskValue(FieldMask.of("a.b", "c"))))),
        build(jacksonLossless(FAMILY, "wkt-mask-empty", wkt(new V.MaskValue(FieldMask.empty())))),
        build(jacksonLossless(FAMILY, "wkt-text-empty", wkt(new V.TextValue("")))),
        build(jacksonLossless(FAMILY, "wkt-unset", OneofWkt.builder().build())),
        build(
            jacksonLossless(
                FAMILY,
                "digit-bytes",
                digit(new DigitOneof.Pick2way.PickBlobValue(Bytes.of(new byte[] {1, 2, 3}))))),
        build(
            jacksonLossless(
                    FAMILY,
                    "digit-timestamp",
                    digit(
                        new DigitOneof.Pick2way.PickAtValue(
                            Instant.ofEpochSecond(1_700_000_000L, 5))))
                .expectedAfterTrip(avroJson, digitAtWholeMicros())
                .expectedAfterTrip(avroBinary, digitAtWholeMicros())),
        build(
            jacksonLossless(
                FAMILY,
                "digit-timestamp-epoch",
                digit(new DigitOneof.Pick2way.PickAtValue(Instant.EPOCH)))),
        build(jacksonLossless(FAMILY, "digit-struct", digit(digitStruct()))),
        build(jacksonLossless(FAMILY, "digit-enum", digit(Hue.HUE_RED))),
        build(jacksonLossless(FAMILY, "digit-message", digit(Part.builder().id(7).build()))),
        build(
            jacksonLossless(
                FAMILY, "digit-scalar", digit(new DigitOneof.Pick2way.PickCountValue(42)))),
        build(jacksonLossless(FAMILY, "digit-unset", DigitOneof.builder().build())),
        build(jacksonLossless(FAMILY, "happening-at", happeningAt())),
        build(jacksonLossless(FAMILY, "happening-blob", happeningBlob())));
  }

  private static DigitOneof digitAtWholeMicros() {
    return digit(new DigitOneof.Pick2way.PickAtValue(Instant.ofEpochSecond(1_700_000_000L)));
  }

  private static Selection selection(Selection.Choice choice) {
    return Selection.builder().choice(choice).build();
  }

  private static Part part(int id, String name) {
    return Part.builder().id(id).name(name).build();
  }

  private static SnakeOneof snake(SnakeOneof.OneofField member) {
    return SnakeOneof.builder().oneofField(member).build();
  }

  private static OneofInterleaved interleaved(O o, P p, int first, int mid, String... tail) {
    return OneofInterleaved.builder().first(first).o(o).mid(mid).tail(List.of(tail)).p(p).build();
  }

  private static OneofWkt wkt(V member) {
    return OneofWkt.builder().v(member).build();
  }

  private static DigitOneof digit(DigitOneof.Pick2way member) {
    return DigitOneof.builder().pick2way(member).build();
  }

  private static DigitOneof.Pick2way digitStruct() {
    Struct struct =
        Struct.newBuilder()
            .putFields("name", Value.newBuilder().setStringValue("recordbuf").build())
            .putFields("count", Value.newBuilder().setNumberValue(2.5).build())
            .putFields(
                "nested",
                Value.newBuilder()
                    .setStructValue(
                        Struct.newBuilder()
                            .putFields("flag", Value.newBuilder().setBoolValue(true).build()))
                    .build())
            .build();
    return new DigitOneof.Pick2way.PickStructValue(DynamicWkt.struct(struct));
  }

  /** The Timestamp member of the oneof with the overridden discriminator. */
  public static Happening happeningAt() {
    return Happening.builder()
        .id(7)
        .when(new Happening.When.AtValue(Instant.ofEpochSecond(1_763_614_896L, 789_000_000)))
        .build();
  }

  /** The bytes member of the oneof with the overridden discriminator. */
  public static Happening happeningBlob() {
    return Happening.builder()
        .id(7)
        .when(new Happening.When.BlobValue(Bytes.of(new byte[] {1, 2, 3})))
        .build();
  }
}
