package bijnagte.recordbuf.fixture.wideshapes;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import bijnagte.recordbuf.fixture.golden.format.AvroBinaryFormat;
import bijnagte.recordbuf.fixture.wideshapes.rec.Color;
import bijnagte.recordbuf.fixture.wideshapes.rec.Leaf;
import bijnagte.recordbuf.fixture.wideshapes.rec.NarrowA;
import bijnagte.recordbuf.fixture.wideshapes.rec.NarrowB;
import bijnagte.recordbuf.fixture.wideshapes.rec.Wide;
import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.FieldMask;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import bijnagte.recordbuf.runtime.validation.ViolationCollector;
import com.google.protobuf.ByteString;
import com.google.protobuf.BytesValue;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.Int32Value;
import com.google.protobuf.Int64Value;
import com.google.protobuf.StringValue;
import com.google.protobuf.Struct;
import com.google.protobuf.Timestamp;
import com.google.protobuf.Value;
import jakarta.validation.ConstraintViolation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The chunked codec path against the narrow one. {@code Wide} (31 write slots) is encoded, sized
 * and decoded in parts through the builder carrier; {@code NarrowA} and {@code NarrowB} carry the
 * same fields under the same numbers and stay on the narrow path, so the wide codec is checked
 * against the narrow codec, and both against the protobuf-java reference the fixture build
 * generates.
 *
 * <p>The not_null message and WKT, the nested messages, the format fields, the maps (typed key,
 * typed value, message values), the packed and unpacked repeated scalars and the oneof members are
 * the shapes the codec writers handle per kind; a refactor of those writers must leave every
 * assertion here untouched.
 */
class WideShapesTest {

  private static final JsonMapper JSON = new JsonMapper();

  private static final UUID UID = UUID.fromString("9b2f3c1e-4d5a-7f60-8e9b-1c2d3e4f5a6b");
  private static final UUID OTHER_UID = UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final URI LINK = URI.create("https://example.com/a");
  private static final URI OTHER_LINK = URI.create("https://example.com/b");

  /** The oneof members, by case number; see {@link #wideOf} and {@link #narrowBOf}. */
  private static final int PICK_CASES = 6;

  // --- values -------------------------------------------------------------------------------

  private static Leaf leaf(String name, @Nullable UUID ref, long seconds) {
    return Leaf.builder().name(name).ref(ref).at(Instant.ofEpochSecond(seconds)).build();
  }

  private static ObjectNode doc() {
    return (ObjectNode) JSON.readTree("{\"k\":\"v\"}");
  }

  private static NarrowA.Builder narrowAFields() {
    return NarrowA.builder()
        .owner(leaf("owner", UID, 10))
        .created(Instant.ofEpochSecond(20))
        .child(leaf("child", null, 30))
        .children(List.of(leaf("c1", OTHER_UID, 40), leaf("c2", null, 50)))
        .uid(UID)
        .links(List.of(LINK, OTHER_LINK))
        .byUid(Map.of(OTHER_UID, "x"))
        .byLink(Map.of("k", LINK))
        .leaves(Map.of("l", leaf("mapped", null, 60)))
        .colors(Map.of("c", Color.COLOR_RED))
        .packedInts(List.of(1, 300, -1))
        .unpackedInts(List.of(4, 5, -2))
        .shades(List.of(Color.COLOR_RED, Color.COLOR_GREEN))
        .count(7)
        .note("n")
        .color(Color.COLOR_GREEN);
  }

  /** {@code NarrowA} with every field set. */
  private static NarrowA narrowA() {
    return narrowAFields().build();
  }

  private static NarrowB.Builder narrowBFields() {
    return NarrowB.builder()
        .span(Duration.ofSeconds(3, 500))
        .mask(FieldMask.of("a.b", "c"))
        .marker(Empty.INSTANCE)
        .maybeCount(0)
        .maybeText("")
        .maybeBlob(Bytes.of(new byte[] {1, 2}))
        .doc(doc())
        .stamps(List.of(Instant.ofEpochSecond(1), Instant.ofEpochSecond(5, 7)))
        .totals(List.of(0L, 5L))
        .blob(Bytes.of(new byte[] {9}));
  }

  /** {@code NarrowB} with every field set and oneof case {@code pickCase} (0 leaves it unset). */
  private static NarrowB narrowBOf(int pickCase) {
    NarrowB.Builder b = narrowBFields();
    return switch (pickCase) {
      case 0 -> b.build();
      case 1 -> b.pick(new NarrowB.Pick.PickIntValue(5)).build();
      case 2 -> b.pick(Color.COLOR_GREEN).build();
      case 3 -> b.pick(leaf("picked", null, 70)).build();
      case 4 -> b.pick(new NarrowB.Pick.PickTimeValue(Instant.ofEpochSecond(80))).build();
      case 5 -> b.pick(new NarrowB.Pick.PickLabelValue("p")).build();
      default -> throw new IllegalArgumentException("pick case " + pickCase);
    };
  }

  /** {@code Wide} holding the same values as {@link #narrowA()} and {@code narrowBOf(pickCase)}. */
  private static Wide wideOf(int pickCase) {
    NarrowA a = narrowA();
    NarrowB b = narrowBOf(pickCase);
    Wide.Builder w =
        Wide.builder()
            .owner(a.owner())
            .created(a.created())
            .child(a.child())
            .children(a.children())
            .uid(a.uid())
            .links(a.links())
            .byUid(a.byUid())
            .byLink(a.byLink())
            .leaves(a.leaves())
            .colors(a.colors())
            .packedInts(a.packedInts())
            .unpackedInts(a.unpackedInts())
            .shades(a.shades())
            .count(a.count())
            .note(a.note())
            .color(a.color())
            .span(b.span())
            .mask(b.mask())
            .marker(b.marker())
            .maybeCount(b.maybeCount())
            .maybeText(b.maybeText())
            .maybeBlob(b.maybeBlob())
            .doc(b.doc())
            .stamps(b.stamps())
            .totals(b.totals())
            .blob(b.blob());
    return switch (pickCase) {
      case 0 -> w.build();
      case 1 -> w.pick(new Wide.Pick.PickIntValue(5)).build();
      case 2 -> w.pick(Color.COLOR_GREEN).build();
      case 3 -> w.pick(leaf("picked", null, 70)).build();
      case 4 -> w.pick(new Wide.Pick.PickTimeValue(Instant.ofEpochSecond(80))).build();
      case 5 -> w.pick(new Wide.Pick.PickLabelValue("p")).build();
      default -> throw new IllegalArgumentException("pick case " + pickCase);
    };
  }

  /** The protobuf-java reference holding the same values as {@code wideOf(pickCase)}. */
  private static bijnagte.recordbuf.fixture.wideshapes.Wide referenceOf(int pickCase) {
    var w = bijnagte.recordbuf.fixture.wideshapes.Wide.newBuilder();
    w.setOwner(referenceLeaf("owner", UID, 10))
        .setCreated(timestamp(20, 0))
        .setChild(referenceLeaf("child", null, 30))
        .addChildren(referenceLeaf("c1", OTHER_UID, 40))
        .addChildren(referenceLeaf("c2", null, 50))
        .setUid(UID.toString())
        .addLinks(LINK.toString())
        .addLinks(OTHER_LINK.toString())
        .putByUid(OTHER_UID.toString(), "x")
        .putByLink("k", LINK.toString())
        .putLeaves("l", referenceLeaf("mapped", null, 60))
        .putColors("c", bijnagte.recordbuf.fixture.wideshapes.Color.COLOR_RED)
        .addAllPackedInts(List.of(1, 300, -1))
        .addAllUnpackedInts(List.of(4, 5, -2))
        .addShades(bijnagte.recordbuf.fixture.wideshapes.Color.COLOR_RED)
        .addShades(bijnagte.recordbuf.fixture.wideshapes.Color.COLOR_GREEN)
        .setCount(7)
        .setNote("n")
        .setColor(bijnagte.recordbuf.fixture.wideshapes.Color.COLOR_GREEN)
        .setSpan(com.google.protobuf.Duration.newBuilder().setSeconds(3).setNanos(500))
        .setMask(com.google.protobuf.FieldMask.newBuilder().addPaths("a.b").addPaths("c"))
        .setMarker(com.google.protobuf.Empty.getDefaultInstance())
        .setMaybeCount(Int32Value.of(0))
        .setMaybeText(StringValue.of(""))
        .setMaybeBlob(BytesValue.of(ByteString.copyFrom(new byte[] {1, 2})))
        .setDoc(Struct.newBuilder().putFields("k", Value.newBuilder().setStringValue("v").build()))
        .addStamps(timestamp(1, 0))
        .addStamps(timestamp(5, 7))
        .addTotals(Int64Value.of(0))
        .addTotals(Int64Value.of(5))
        .setBlob(ByteString.copyFrom(new byte[] {9}));
    switch (pickCase) {
      case 0 -> {}
      case 1 -> w.setPickInt(5);
      case 2 -> w.setPickColor(bijnagte.recordbuf.fixture.wideshapes.Color.COLOR_GREEN);
      case 3 -> w.setPickLeaf(referenceLeaf("picked", null, 70));
      case 4 -> w.setPickTime(timestamp(80, 0));
      case 5 -> w.setPickLabel("p");
      default -> throw new IllegalArgumentException("pick case " + pickCase);
    }
    return w.build();
  }

  private static bijnagte.recordbuf.fixture.wideshapes.Leaf referenceLeaf(
      String name, @Nullable UUID ref, long seconds) {
    var leaf = bijnagte.recordbuf.fixture.wideshapes.Leaf.newBuilder();
    leaf.setName(name).setAt(timestamp(seconds, 0));
    if (ref != null) {
      leaf.setRef(ref.toString());
    }
    return leaf.build();
  }

  private static Timestamp timestamp(long seconds, int nanos) {
    return Timestamp.newBuilder().setSeconds(seconds).setNanos(nanos).build();
  }

  /** {@code Wide} with only the not_null fields: the smallest record that can be built. */
  private static Wide minimalWide() {
    return Wide.builder().owner(leaf("o", null, 1)).created(Instant.ofEpochSecond(2)).build();
  }

  // --- the wide codec against the narrow codec ----------------------------------------------

  @Test
  void wideEncodingIsTheTwoNarrowEncodingsConcatenated() throws IOException {
    for (int pick = 0; pick < PICK_CASES; pick++) {
      byte[] narrow = concat(narrowA().toByteArray(), narrowBOf(pick).toByteArray());

      assertArrayEquals(narrow, wideOf(pick).toByteArray(), "pick case " + pick);
    }
  }

  @Test
  void wideRoundTripsEveryOneofCase() throws IOException {
    for (int pick = 0; pick < PICK_CASES; pick++) {
      Wide wide = wideOf(pick);

      assertEquals(wide, Wide.fromBytes(wide.toByteArray()), "pick case " + pick);
    }
  }

  @Test
  void wideAndNarrowDecodeTheSameBytesToTheSameFields() throws IOException {
    for (int pick = 0; pick < PICK_CASES; pick++) {
      byte[] aBytes = narrowA().toByteArray();
      byte[] bBytes = narrowBOf(pick).toByteArray();

      Wide wide = Wide.fromBytes(concat(aBytes, bBytes));
      NarrowA a = NarrowA.fromBytes(aBytes);
      NarrowB b = NarrowB.fromBytes(bBytes);

      assertSameFields(wide, a, b);
      assertEquals(wideOf(pick), wide, "pick case " + pick);
    }
  }

  @Test
  void minimalWideRoundTripsAndMatchesProtobufJava() throws IOException {
    Wide wide = minimalWide();
    byte[] bytes = wide.toByteArray();

    var reference =
        bijnagte.recordbuf.fixture.wideshapes.Wide.newBuilder()
            .setOwner(referenceLeaf("o", null, 1))
            .setCreated(timestamp(2, 0))
            .build();

    assertArrayEquals(reference.toByteArray(), bytes);
    assertEquals(wide, Wide.fromBytes(bytes));
    assertEquals(wide, Wide.fromBytes(reference.toByteArray()));
  }

  @Test
  void aPresentEmptyDecodesAsPresentAndIsWrittenBack() throws IOException {
    // A well-known type is a message field, so it has presence: the marker (19) protobuf-java
    // writes when set decodes as Empty, not as absent, and is written back.
    byte[] wire = concat(minimalWide().toByteArray(), message(19, new byte[0]));

    Wide decoded = Wide.fromBytes(wire);

    assertEquals(Empty.INSTANCE, decoded.marker());
    assertNull(minimalWide().marker());
    assertArrayEquals(wire, decoded.toByteArray());
    assertTrue(bijnagte.recordbuf.fixture.wideshapes.Wide.parseFrom(wire).hasMarker());
  }

  @Test
  void wideEncodingMatchesProtobufJavaForEveryOneofCase() throws IOException {
    for (int pick = 0; pick < PICK_CASES; pick++) {
      byte[] reference = referenceOf(pick).toByteArray();

      assertArrayEquals(reference, wideOf(pick).toByteArray(), "pick case " + pick);
      assertEquals(wideOf(pick), Wide.fromBytes(reference), "pick case " + pick);
    }
  }

  @Test
  void aNarrowDecodeKeepsTheOtherHalfAsUnknownFieldsAndReEmitsIt() throws IOException {
    byte[] wire = wideOf(3).toByteArray();

    NarrowA a = NarrowA.fromBytes(wire);

    assertFalse(a.unknownFields().isEmpty());
    assertArrayEquals(wire, a.toByteArray());
  }

  @Test
  void anUnknownFieldSurvivesTheWideRoundTrip() throws IOException {
    byte[] wire = concat(wideOf(1).toByteArray(), varintField(100, 42));

    Wide decoded = Wide.fromBytes(wire);

    assertFalse(decoded.unknownFields().isEmpty());
    assertArrayEquals(wire, decoded.toByteArray());
    assertArrayEquals(
        wire,
        bijnagte.recordbuf.fixture.wideshapes.Wide.parseFrom(wire).toByteArray(),
        "protobuf-java keeps the unknown field the same way");
  }

  // --- wire type mismatches -----------------------------------------------------------------

  @Test
  void aKnownFieldWithTheWrongWireTypeIsKeptAsUnknownInEveryPart() throws IOException {
    // 14 (count, a varint) in part 0, 26 (blob, length-delimited) and 30 (pick_int, a varint) in
    // part 1.
    byte[] base = minimalWide().toByteArray();
    byte[] wrongCount = fixed32Field(14, 1);
    byte[] wrongBlob = varintField(26, 5);
    byte[] wrongPick = fixed64Field(30, 7);

    for (byte[] wrong : List.of(wrongCount, wrongBlob, wrongPick)) {
      byte[] wire = concat(base, wrong);

      Wide decoded = Wide.fromBytes(wire);

      assertEquals(minimalWide().count(), decoded.count());
      assertNull(decoded.pick());
      assertFalse(decoded.unknownFields().isEmpty());
      assertArrayEquals(wire, decoded.toByteArray());
      assertArrayEquals(
          wire, bijnagte.recordbuf.fixture.wideshapes.Wide.parseFrom(wire).toByteArray());
    }
  }

  // --- repeated scalar framing --------------------------------------------------------------

  @Test
  void anUnpackedRepeatedScalarIsWrittenOneTagPerElementAndPackedOnesAsOneGroup()
      throws IOException {
    Wide wide =
        minimalWide().toBuilder()
            .packedInts(List.of(1, 2, 3))
            .unpackedInts(List.of(1, 2, 3))
            .build();

    byte[] expected =
        concat(
            minimalWide().toByteArray(),
            packedInts(11, 1, 2, 3),
            varintField(12, 1),
            varintField(12, 2),
            varintField(12, 3));

    assertArrayEquals(expected, wide.toByteArray());
    assertArrayEquals(
        expected,
        bijnagte.recordbuf.fixture.wideshapes.Wide.newBuilder()
            .setOwner(referenceLeaf("o", null, 1))
            .setCreated(timestamp(2, 0))
            .addAllPackedInts(List.of(1, 2, 3))
            .addAllUnpackedInts(List.of(1, 2, 3))
            .build()
            .toByteArray());
  }

  @Test
  void bothRepeatedScalarFieldsReadPackedAndUnpackedInput() throws IOException {
    byte[] base = minimalWide().toByteArray();
    byte[] packed = concat(packedInts(11, 1, 2, 3), packedInts(12, 4, 5));
    byte[] unpacked =
        concat(
            varintField(11, 1),
            varintField(11, 2),
            varintField(11, 3),
            varintField(12, 4),
            varintField(12, 5));

    for (byte[] input : List.of(packed, unpacked)) {
      Wide decoded = Wide.fromBytes(concat(base, input));

      assertEquals(List.of(1, 2, 3), decoded.packedInts());
      assertEquals(List.of(4, 5), decoded.unpackedInts());
    }
  }

  // --- maps ---------------------------------------------------------------------------------

  @Test
  void mapsWithATypedKeyATypedValueAndMessageAndEnumValuesRoundTrip() throws IOException {
    Wide wide = wideOf(0);

    Wide decoded = Wide.fromBytes(wide.toByteArray());

    assertEquals(Map.of(OTHER_UID, "x"), decoded.byUid());
    assertEquals(Map.of("k", LINK), decoded.byLink());
    assertEquals(Map.of("l", leaf("mapped", null, 60)), decoded.leaves());
    assertEquals(Map.of("c", Color.COLOR_RED), decoded.colors());
  }

  // --- violations ---------------------------------------------------------------------------

  /** The wire bytes of a {@code Leaf}: an optional {@code at} and an optional raw {@code ref}. */
  private static byte[] leafBytes(boolean withAt, @Nullable String rawRef) throws IOException {
    byte[] at = withAt ? message(3, varintField(1, 1)) : new byte[0];
    byte[] ref = rawRef == null ? new byte[0] : stringField(2, rawRef);
    return concat(ref, at);
  }

  /** The first half of the violating payload: fields 1 to 9, without {@code created} (2). */
  private static byte[] violatingA() throws IOException {
    return concat(
        message(1, leafBytes(false, "nope")),
        message(3, leafBytes(true, "bad-child")),
        message(4, leafBytes(true, null)),
        message(4, leafBytes(false, null)),
        stringField(5, "not-a-uuid"),
        stringField(6, "ht!tp://x"),
        message(7, concat(stringField(1, "not-a-uuid"), stringField(2, "v"))),
        message(8, concat(stringField(1, "k"), stringField(2, "ht!tp://bad"))),
        message(9, concat(stringField(1, "k"), message(2, leafBytes(false, null)))));
  }

  /** The second half: {@code pick_leaf} (32) missing its {@code at}. */
  private static byte[] violatingB() throws IOException {
    return message(32, leafBytes(false, null));
  }

  private static List<String> paths(RecordViolationException e) {
    List<String> out = new ArrayList<>();
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      out.add(v.getPropertyPath().toString());
    }
    return out;
  }

  @Test
  void aWideDecodeReportsEveryViolationOnceInWireOrderThenTheAbsentNotNullFields()
      throws IOException {
    // `owner` is reported exactly once: its failed decode is reported under its own fields
    // (owner.ref, owner.at), and the constructor's null for the same property is not
    // re-reported on top of them.
    byte[] wire = concat(violatingA(), violatingB());

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> Wide.fromBytes(wire));

    assertEquals(
        List.of(
            "owner.ref",
            "owner.at",
            "child.ref",
            "children[1].at",
            "uid",
            "links[0]",
            "byUid",
            "byLink[k]",
            "leaves[k].at",
            "pickLeaf.at",
            "created"),
        paths(e));
    assertEquals(11, e.totalViolations());
    assertFalse(e.truncated());
    assertSame(Wide.class, e.recordClass());
  }

  @Test
  void theNarrowDecodesReportTheSameViolationsHalfByHalf() throws IOException {
    RecordViolationException a =
        assertThrows(RecordViolationException.class, () -> NarrowA.fromBytes(violatingA()));
    RecordViolationException b =
        assertThrows(RecordViolationException.class, () -> NarrowB.fromBytes(violatingB()));

    assertEquals(
        List.of(
            "owner.ref",
            "owner.at",
            "child.ref",
            "children[1].at",
            "uid",
            "links[0]",
            "byUid",
            "byLink[k]",
            "leaves[k].at",
            "created"),
        paths(a));
    assertEquals(List.of("pickLeaf.at"), paths(b));
  }

  @Test
  void anAbsentNotNullMessageAndWktAreReportedFromTheWideDecodeAlone() {
    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> Wide.fromBytes(new byte[0]));

    assertEquals(List.of("owner", "created"), paths(e));
    assertEquals(2, e.totalViolations());
  }

  @Test
  void aWideDecodeCapsTheReportedViolationsAndCountsAllOfThem() throws IOException {
    int bad = 150;
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (int i = 0; i < bad; i++) {
      out.writeBytes(stringField(6, "ht!tp://bad" + i));
    }
    byte[] wire = out.toByteArray();

    RecordViolationException wide =
        assertThrows(RecordViolationException.class, () -> Wide.fromBytes(wire));
    RecordViolationException narrow =
        assertThrows(RecordViolationException.class, () -> NarrowA.fromBytes(wire));

    for (RecordViolationException e : List.of(wide, narrow)) {
      assertEquals(ViolationCollector.MAX_VIOLATIONS, e.getConstraintViolations().size());
      assertEquals(bad + 2, e.totalViolations());
      assertTrue(e.truncated());
    }
  }

  // --- helpers ------------------------------------------------------------------------------

  private static void assertSameFields(Wide wide, NarrowA a, NarrowB b) {
    assertEquals(a.owner(), wide.owner());
    assertEquals(a.created(), wide.created());
    assertEquals(a.child(), wide.child());
    assertEquals(a.children(), wide.children());
    assertEquals(a.uid(), wide.uid());
    assertEquals(a.links(), wide.links());
    assertEquals(a.byUid(), wide.byUid());
    assertEquals(a.byLink(), wide.byLink());
    assertEquals(a.leaves(), wide.leaves());
    assertEquals(a.colors(), wide.colors());
    assertEquals(a.packedInts(), wide.packedInts());
    assertEquals(a.unpackedInts(), wide.unpackedInts());
    assertEquals(a.shades(), wide.shades());
    assertEquals(a.count(), wide.count());
    assertEquals(a.note(), wide.note());
    assertEquals(a.color(), wide.color());
    assertEquals(b.span(), wide.span());
    assertEquals(b.mask(), wide.mask());
    assertEquals(b.marker(), wide.marker());
    assertEquals(b.maybeCount(), wide.maybeCount());
    assertEquals(b.maybeText(), wide.maybeText());
    assertEquals(b.maybeBlob(), wide.maybeBlob());
    assertEquals(b.doc(), wide.doc());
    assertEquals(b.stamps(), wide.stamps());
    assertEquals(b.totals(), wide.totals());
    assertEquals(b.blob(), wide.blob());
    // The oneof wrappers are distinct types per message; the flat JSON accessors compare cases.
    assertEquals(b.pickType(), wide.pickType());
    assertEquals(b.pickInt(), wide.pickInt());
    assertEquals(b.pickColor(), wide.pickColor());
    assertEquals(b.pickLeaf(), wide.pickLeaf());
    assertEquals(b.pickTime(), wide.pickTime());
    assertEquals(b.pickLabel(), wide.pickLabel());
  }

  private static byte[] concat(byte[]... parts) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      out.writeBytes(part);
    }
    return out.toByteArray();
  }

  /** Writes with a {@link CodedOutputStream} and returns the bytes. */
  private interface Writer {
    void write(CodedOutputStream out) throws IOException;
  }

  private static byte[] bytes(Writer writer) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CodedOutputStream stream = CodedOutputStream.newInstance(out);
    writer.write(stream);
    stream.flush();
    return out.toByteArray();
  }

  private static byte[] varintField(int number, int value) throws IOException {
    return bytes(out -> out.writeInt32(number, value));
  }

  private static byte[] fixed32Field(int number, int value) throws IOException {
    return bytes(out -> out.writeFixed32(number, value));
  }

  private static byte[] fixed64Field(int number, long value) throws IOException {
    return bytes(out -> out.writeFixed64(number, value));
  }

  private static byte[] stringField(int number, String text) throws IOException {
    return bytes(out -> out.writeString(number, text));
  }

  /** One length-delimited field holding {@code payload}. */
  private static byte[] message(int number, byte[] payload) throws IOException {
    return bytes(out -> out.writeByteArray(number, payload));
  }

  /** One packed repeated int32 group. */
  private static byte[] packedInts(int number, int... values) throws IOException {
    byte[] body =
        bytes(out -> {
          for (int v : values) {
            out.writeInt32NoTag(v);
          }
        });
    return message(number, body);
  }

  /**
   * The chunked Avro wrapper of {@code Wide} and the narrow wrappers of the same fields, every
   * field set and each oneof case: the custom coders and the indexed {@code get} and {@code put}
   * write the same bytes, and every path (a reversed writer included) reads them back to the
   * record.
   */
  @Test
  void avroWrappersAgreeAcrossThePathsForWideAndNarrowRecords() throws Exception {
    AvroBinaryFormat custom = new AvroBinaryFormat();
    List<Object> records = new ArrayList<>();
    records.add(narrowA());
    for (int pick = 0; pick < PICK_CASES; pick++) {
      records.add(narrowBOf(pick));
      records.add(wideOf(pick));
    }
    for (Object record : records) {
      byte[] bytes = custom.serialize(record);
      // The Avro schema keeps a repeated timestamp to the millisecond, so the record that comes
      // back is the custom path's, which the other paths must match.
      Object expected = custom.deserialize(bytes, record.getClass());
      for (GoldenFormat variant : custom.variants()) {
        GoldenFormat.Binary path = (GoldenFormat.Binary) variant;
        if (!path.reverseOnly()) {
          assertArrayEquals(bytes, path.serialize(record), path.label());
        }
        assertEquals(expected, path.deserialize(bytes, record.getClass()), path.label());
      }
    }
  }
}
