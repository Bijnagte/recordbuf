package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import bijnagte.recordbuf.fixture.all.rec.Lists;
import bijnagte.recordbuf.fixture.all.rec.Maps;
import bijnagte.recordbuf.fixture.all.rec.Nesting;
import bijnagte.recordbuf.fixture.all.rec.Part;
import bijnagte.recordbuf.fixture.golden.format.ReferenceMessages;
import bijnagte.recordbuf.runtime.Bytes;
import com.google.protobuf.ByteString;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.Descriptors.EnumValueDescriptor;
import com.google.protobuf.DynamicMessage;
import com.google.protobuf.Message;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The collection checks that are not goldens, over {@link Lists}, {@link Nesting} and {@link Maps}:
 * a packed field decoded from unpacked input, builder semantics, and map entries with a missing key
 * or value decoded from hand-built bytes. They replace {@code PackedTest}'s unpacked decode, {@code
 * MessageBuilderTest}'s builder checks and {@code MapValuesEntryTest}.
 */
class AllCasesCollectionsTest {

  private static final String LISTS = "bijnagte.recordbuf.fixture.all.Lists";
  private static final String MAPS = "bijnagte.recordbuf.fixture.all.Maps";

  private static Part part(int id, String name) {
    return Part.builder().id(id).name(name).build();
  }

  /**
   * An {@code int32} list written unpacked, one varint tag per element, decodes to the same record
   * as protobuf-java's parse of the same bytes.
   */
  @Test
  void unpackedInput_decodesIntoThePackedField() throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    CodedOutputStream out = CodedOutputStream.newInstance(bytes);
    for (int value : List.of(1, 2)) {
      out.writeInt32(1, value);
    }
    out.flush();
    byte[] unpacked = bytes.toByteArray();

    Lists decoded = Lists.fromBytes(unpacked);

    assertEquals(
        List.of(1, 2),
        ReferenceMessages.get(ReferenceMessages.parse(LISTS, unpacked), "i32s"),
        "the reference parser reads the unpacked form");
    assertEquals(Lists.builder().i32s(List.of(1, 2)).build(), decoded);
  }

  @Test
  void freshBuilderWithSettersRoundTrips() throws Exception {
    Nesting.Builder b = Nesting.builder();
    b.single(part(7, "seven"));
    // The component-named setter replaces the whole value (value-only semantics); a second call to
    // items(...) overrides, it does not append.
    b.items(List.of(part(1, "one"), part(2, "two")));

    Nesting v = b.build();
    assertEquals(part(7, "seven"), v.single());
    assertEquals(List.of(part(1, "one"), part(2, "two")), v.items());

    // A builder-built value round-trips through the wire.
    assertEquals(v, Nesting.fromBytes(v.toByteArray()));
  }

  @Test
  void freshBuilderYieldsProto3Defaults() {
    Nesting defaultV = Nesting.builder().build();
    assertNull(defaultV.single(), "fresh builder leaves singular message absent (null)");
    assertEquals(List.of(), defaultV.items(), "fresh builder leaves repeated message empty");
  }

  @Test
  void toBuilderCopyIsDefensive() {
    Nesting original =
        Nesting.builder().single(part(7, "seven")).items(List.of(part(1, "one"))).build();

    Nesting.Builder b = original.toBuilder();
    List<Part> mutated = new ArrayList<>(original.items());
    mutated.remove(0);
    b.items(mutated);

    Nesting rebuilt = b.build();
    // The builder's items were copied from the source, so mutating the input list through the
    // builder did not reach the original record's components.
    assertEquals(List.of(part(1, "one")), original.items());
    assertEquals(List.of(), rebuilt.items());
    assertEquals(part(7, "seven"), rebuilt.single());
  }

  private static DynamicMessage defaultNested() {
    return DynamicMessage.getDefaultInstance(ReferenceMessages.descriptor(MAPS + ".Nested"));
  }

  private static Object nestedA(Object nested) {
    return ReferenceMessages.get((Message) nested, "a");
  }

  private static byte[] bytes(int... values) {
    byte[] result = new byte[values.length];
    for (int i = 0; i < values.length; i++) {
      result[i] = (byte) values[i];
    }
    return result;
  }

  /** A map entry that holds only its key decodes to the value type's default. */
  @Test
  void entryWithoutValue_decodesToTheDefaultValue() throws IOException {
    // Fields 4..7, each an entry that holds only the key ("k", or 5 for the int32 key).
    byte[] wire =
        bytes(
            0x22, 0x03, 0x0A, 0x01, 0x6B, // blobs {"k"}
            0x2A, 0x03, 0x0A, 0x01, 0x6B, // nested {"k"}
            0x32, 0x03, 0x0A, 0x01, 0x6B, // colors {"k"}
            0x3A, 0x02, 0x08, 0x05); // nested_by_number {5}

    Maps decoded = Maps.fromBytes(wire);

    assertEquals(Map.of("k", Bytes.empty()), decoded.blobs());
    assertEquals(Map.of("k", Maps.Nested.builder().build()), decoded.nested());
    assertEquals(Map.of("k", Maps.Color.RED), decoded.colors());
    assertEquals(Map.of(5, Maps.Nested.builder().build()), decoded.nestedByNumber());

    DynamicMessage reference = ReferenceMessages.parse(MAPS, wire);
    Map<Object, Object> blobs = ReferenceMessages.mapField(reference, "blobs");
    assertEquals(1, blobs.size());
    assertEquals(0, ((ByteString) blobs.get("k")).size());
    assertEquals(defaultNested(), ReferenceMessages.mapField(reference, "nested").get("k"));
    assertEquals(
        "RED",
        ((EnumValueDescriptor) ReferenceMessages.mapField(reference, "colors").get("k")).getName());
    assertEquals(defaultNested(), ReferenceMessages.mapField(reference, "nested_by_number").get(5));
  }

  /** A map entry that holds only its value decodes to the key type's default. */
  @Test
  void entryWithoutKey_decodesToTheDefaultKey() throws IOException {
    byte[] wire =
        bytes(
            0x22, 0x04, 0x12, 0x02, 0x01, 0x02, // blobs {"" -> 01 02}
            0x2A, 0x04, 0x12, 0x02, 0x08, 0x03, // nested {"" -> a=3}
            0x32, 0x02, 0x10, 0x02, // colors {"" -> BLUE}
            0x3A, 0x04, 0x12, 0x02, 0x08, 0x03); // nested_by_number {0 -> a=3}

    Maps decoded = Maps.fromBytes(wire);

    assertEquals(Map.of("", Bytes.of(new byte[] {1, 2})), decoded.blobs());
    assertEquals(Map.of("", Maps.Nested.builder().a(3).build()), decoded.nested());
    assertEquals(Map.of("", Maps.Color.BLUE), decoded.colors());
    assertEquals(Map.of(0, Maps.Nested.builder().a(3).build()), decoded.nestedByNumber());

    DynamicMessage reference = ReferenceMessages.parse(MAPS, wire);
    assertEquals(2, ((ByteString) ReferenceMessages.mapField(reference, "blobs").get("")).size());
    assertEquals(3, nestedA(ReferenceMessages.mapField(reference, "nested").get("")));
    assertEquals(
        "BLUE",
        ((EnumValueDescriptor) ReferenceMessages.mapField(reference, "colors").get("")).getName());
    assertEquals(3, nestedA(ReferenceMessages.mapField(reference, "nested_by_number").get(0)));
  }
}
