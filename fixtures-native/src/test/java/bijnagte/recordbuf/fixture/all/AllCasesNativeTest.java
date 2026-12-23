package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import bijnagte.recordbuf.fixture.all.rec.Canonical;
import bijnagte.recordbuf.fixture.all.rec.Combined;
import bijnagte.recordbuf.fixture.all.rec.Enums;
import bijnagte.recordbuf.fixture.all.rec.Presence;
import bijnagte.recordbuf.fixture.all.rec.PresenceAvroConverter;
import bijnagte.recordbuf.fixture.all.rec.Selection;
import bijnagte.recordbuf.fixture.all.rec.Shade;
import bijnagte.recordbuf.fixture.golden.GoldenAssertions;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import bijnagte.recordbuf.fixture.unrecognized.rec.Level;
import bijnagte.recordbuf.fixture.unrecognized.rec.Levels;
import bijnagte.recordbuf.fixture.unrecognized.rec.LevelsAvroConverter;
import bijnagte.recordbuf.runtime.UnknownField;
import bijnagte.recordbuf.runtime.WireType;
import com.google.protobuf.ByteString;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.util.JsonFormat;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The checks that need the protobuf-java classes and the generated nested Interop of native proto
 * mode, over the all-cases messages: the byte identity of a converter, enum numbers no constant has
 * through a converter, presence of an optional enum, and the canonical proto3 JSON print. They
 * replace the native converter checks of {@code Compat}, {@code Oneof}, the converter checks of
 * {@code InteropEnumInteropTest} and {@code InteropOptionalEnumInteropTest}, and {@code
 * ProtoCanonicalJsonTest}. The protobuf-java reference classes share their simple names with the
 * records, so they are written qualified by package.
 */
class AllCasesNativeTest {

  private static final JsonFormat.Printer CANONICAL_PRINTER = JsonFormat.printer().sortingMapKeys();

  /** A hand-built, independent twin of the converter's output for a populated record. */
  private static bijnagte.recordbuf.fixture.all.Combined handBuiltReference(Combined record) {
    var reference =
        bijnagte.recordbuf.fixture.all.Combined.newBuilder()
            .setI(record.i())
            .setFx(record.fx())
            .setS(record.s())
            .setB(ByteString.copyFrom(record.b().toByteArray()))
            .addAllPacked(record.packed());
    if (record.nested() != null) {
      reference.setNested(partReference(record.nested()));
    }
    for (var part : record.subs()) {
      reference.addSubs(partReference(part));
    }
    record.m().forEach(reference::putM);
    if (record.presence() != null) {
      reference.setPresence(record.presence());
    }
    return reference.build();
  }

  private static bijnagte.recordbuf.fixture.all.Part partReference(
      bijnagte.recordbuf.fixture.all.rec.Part part) {
    return bijnagte.recordbuf.fixture.all.Part.newBuilder()
        .setId(part.id())
        .setName(part.name())
        .build();
  }

  /** {@code Interop.to} is a field copy: its output equals what a user would write by hand. */
  @Test
  void fromRecordProducesAByteIdenticalReference() throws IOException {
    Combined record = CombinedCases.populated();

    assertArrayEquals(
        handBuiltReference(record).toByteArray(),
        Combined.Interop.to(record).toByteArray(),
        "Interop.to(record) must serialize to byte-identical protobuf-java bytes");
  }

  /**
   * The record's own bytes equal the converted reference's wire bytes, and an all-default record
   * converts to a reference that serializes to zero bytes.
   */
  @Test
  void recordBytesAndConverterAgreeOnBytes() throws IOException {
    Combined populated = CombinedCases.populated();
    Combined allDefault = Combined.builder().build();

    assertArrayEquals(
        handBuiltReference(populated).toByteArray(), Combined.Interop.to(populated).toByteArray());
    assertArrayEquals(new byte[0], Combined.Interop.to(allDefault).toByteArray());
    assertArrayEquals(new byte[0], Combined.Interop.to(allDefault).toByteArray());
  }

  /** For every Selection case, the converted reference serializes like the record itself. */
  @Test
  void selectionFromRecordSerializesToTheRecordBytes() throws IOException {
    for (GoldenCase goldenCase : new OneofCases().cases()) {
      if (goldenCase.record() instanceof Selection record) {
        assertEquals(
            record,
            Selection.Interop.from(Selection.Interop.to(record)),
            "Interop round-trip must reproduce the record for " + goldenCase.name());
      }
    }
  }

  /**
   * A message whose singular, repeated, unpacked and oneof enums each hold an undeclared number.
   */
  private static bijnagte.recordbuf.fixture.all.Enums enumsReference() {
    return bijnagte.recordbuf.fixture.all.Enums.newBuilder()
        .setKindValue(99)
        .addPackedKindsValue(Enums.Kind.ALPHA.getNumber())
        .addPackedKindsValue(77)
        .addUnpackedKindsValue(88)
        .setPickedValue(55)
        .build();
  }

  /**
   * An enum number no constant has stays out of the record's enum fields and rides the
   * unknown-field carrier, so Interop and the wire decoder agree.
   */
  @Test
  void undeclaredEnumNumbers_rideTheCarrier() throws Exception {
    var reference = enumsReference();

    Enums fromInterop = Enums.Interop.from(reference);
    Enums fromBytes =
        Enums.Interop.from(bijnagte.recordbuf.fixture.all.Enums.parseFrom(reference.toByteArray()));

    assertEquals(Enums.Kind.KIND_ZERO, fromInterop.kind());
    assertEquals(List.of(Enums.Kind.ALPHA), fromInterop.packedKinds());
    assertEquals(List.of(), fromInterop.unpackedKinds());
    assertNull(fromInterop.choice());
    assertEquals(
        List.of(2L, 3L, 5L, 9L),
        fromInterop.unknownFields().fields().stream()
            .map(field -> (long) field.fieldNumber())
            .sorted()
            .toList());
    assertEquals(fromBytes, fromInterop);
  }

  /**
   * The numbers survive {@code Interop.to} and a re-encode: the reference reads the same message.
   */
  @Test
  void undeclaredEnumNumbers_surviveTheRoundTrips() throws Exception {
    var reference = enumsReference();
    Enums record =
        Enums.Interop.from(bijnagte.recordbuf.fixture.all.Enums.parseFrom(reference.toByteArray()));

    assertEquals(reference, Enums.Interop.to(record));
    assertEquals(
        reference,
        bijnagte.recordbuf.fixture.all.Enums.parseFrom(Enums.Interop.to(record).toByteArray()));
  }

  /**
   * Unknown fields of every wire type, a group in a group among them, survive {@code Interop} and
   * the Avro converter. They are in the order protobuf-java writes them.
   */
  @Test
  void unknownFieldsOfEveryWireType_surviveInteropAndAvro() throws Exception {
    byte[] message = {
      (byte) 0x50,
      (byte) 0x96,
      1, // 10: a varint
      0x5d,
      1,
      2,
      3,
      4, // 11: 4 bytes
      0x61,
      1,
      2,
      3,
      4,
      5,
      6,
      7,
      8, // 12: 8 bytes
      0x6a,
      2,
      'h',
      'i', // 13: 2 bytes with their length
      0x73, // 14: a group
      0x08,
      7,
      0x11,
      1,
      2,
      3,
      4,
      5,
      6,
      7,
      8,
      0x1a,
      1,
      'x',
      0x25,
      1,
      2,
      3,
      4, //
      0x2b,
      0x08,
      1,
      0x2c, // a group in it
      0x74
    };
    var reference = bijnagte.recordbuf.fixture.all.Presence.parseFrom(message);

    Presence record = Presence.Interop.from(reference);

    assertEquals(
        List.of(
            WireType.VARINT,
            WireType.FIXED32,
            WireType.I64,
            WireType.LENGTH_DELIMITED,
            WireType.START_GROUP),
        record.unknownFields().fields().stream().map(UnknownField::wireType).toList());
    assertEquals(reference, Presence.Interop.to(record));
    assertEquals(record, PresenceAvroConverter.toRecord(PresenceAvroConverter.fromRecord(record)));
    assertEquals(4, record.unknownFields().withoutVarints(10, 14).fields().size());
  }

  /** The numbers a map's enum has no constant for go through {@code Interop} and Avro. */
  @Test
  void unrecognizedNumbersOfAMap_surviveInteropAndAvro() throws Exception {
    var reference =
        bijnagte.recordbuf.fixture.unrecognized.Levels.newBuilder()
            .putByName("a", bijnagte.recordbuf.fixture.unrecognized.Level.LEVEL_LOW)
            .putByNameValue("b", 99)
            .putByIdValue(5L, 98)
            .putByUuidValue("2d7eec83-fbc0-4d95-a5f6-fcdea0c49bca", 97)
            .setLevelValue(96)
            .build();

    Levels record = Levels.Interop.from(reference);

    assertEquals(Map.of("a", Level.LEVEL_LOW, "b", Level.LEVEL_UNSET), record.byName());
    assertEquals("byName[b] = 99", String.valueOf(record.byNameUnrecognized().get("b")));
    assertEquals("level = 96", String.valueOf(record.levelUnrecognized_()));
    assertEquals(reference, Levels.Interop.to(record));
    Levels avro = LevelsAvroConverter.toRecord(LevelsAvroConverter.fromRecord(record));
    assertEquals(record, avro);
    assertEquals(
        Map.of("a", 1),
        Levels.Interop.to(record.toBuilder().byName(Map.of("a", Level.LEVEL_LOW)).build())
            .getByNameValueMap());
  }

  /** An unset optional enum converts to a null record component, not to the zero constant. */
  @Test
  void unsetOptionalEnum_convertsToNull() {
    var reference = bijnagte.recordbuf.fixture.all.Presence.newBuilder().build();

    Presence record = Presence.Interop.from(reference);

    assertNull(record.optShade());
  }

  /** An optional enum set to its zero constant is present and converts to the zero constant. */
  @Test
  void optionalEnumSetToZero_convertsToTheZeroConstant() {
    var reference =
        bijnagte.recordbuf.fixture.all.Presence.newBuilder()
            .setOptShade(bijnagte.recordbuf.fixture.all.Shade.SHADE_ZERO)
            .build();

    Presence record = Presence.Interop.from(reference);

    assertEquals(Shade.SHADE_ZERO, record.optShade());
  }

  private static String canonicalGolden(String caseName) {
    return GoldenStore.classpath().loadText(ScalarCases.FAMILY, caseName, "proto3.json");
  }

  private static bijnagte.recordbuf.fixture.all.Canonical canonicalReference(
      bijnagte.recordbuf.fixture.all.rec.Canonical record)
      throws InvalidProtocolBufferException, IOException {
    return bijnagte.recordbuf.fixture.all.Canonical.parseFrom(
        Canonical.Interop.to(record).toByteArray());
  }

  /**
   * The canonical proto3 JSON print (members in field-number order, map keys sorted) equals the
   * committed golden, member order included.
   */
  @Test
  void canonicalProbeMatchesCommittedCanonicalGolden() throws Exception {
    GoldenAssertions.assertJsonMatches(
        canonicalGolden("canonical-probe"),
        CANONICAL_PRINTER.print(canonicalReference(ScalarCases.canonicalProbe())),
        "all-scalars/canonical-probe.proto3.json");
    GoldenAssertions.assertJsonMatches(
        canonicalGolden("canonical-empty"),
        CANONICAL_PRINTER.print(bijnagte.recordbuf.fixture.all.Canonical.getDefaultInstance()),
        "all-scalars/canonical-empty.proto3.json");
  }

  /** Canonical text is also valid proto3 JSON: printing then re-parsing reproduces the message. */
  @Test
  void canonicalPrintRoundTripsThroughTheParser() throws Exception {
    var reference = canonicalReference(ScalarCases.canonicalProbe());
    String canonical = CANONICAL_PRINTER.omittingInsignificantWhitespace().print(reference);

    var reparsed = bijnagte.recordbuf.fixture.all.Canonical.newBuilder();
    JsonFormat.parser().merge(canonical, reparsed);

    assertEquals(reference, reparsed.build());
    assertEquals(ScalarCases.canonicalProbe(), Canonical.Interop.from(reparsed.build()));
  }
}
