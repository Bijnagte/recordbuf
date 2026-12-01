package bijnagte.recordbuf.plugin.types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ProtoScalarTest {

  private static final Set<String> PROTO_SCALAR_NAMES =
      Set.of(
          "int32",
          "uint32",
          "sint32",
          "fixed32",
          "sfixed32",
          "int64",
          "uint64",
          "sint64",
          "fixed64",
          "sfixed64",
          "float",
          "double",
          "bool",
          "string",
          "bytes");

  @Test
  void coversExactlyTheFifteenProtoScalarNames() {
    assertEquals(15, ProtoScalar.values().length);
    assertEquals(
        PROTO_SCALAR_NAMES,
        Stream.of(ProtoScalar.values()).map(ProtoScalar::protoName).collect(Collectors.toSet()));
  }

  @Test
  void ofResolvesEveryNameToItsConstant() {
    for (ProtoScalar scalar : ProtoScalar.values()) {
      assertSame(scalar, ProtoScalar.of(scalar.protoName()), scalar.name());
    }
  }

  @Test
  void wireIsTheWirePrimitiveEachScalarIsFramedWith() {
    Map<String, WireScalar> expected = new HashMap<>();
    expected.put("int32", WireScalar.INT32);
    expected.put("uint32", WireScalar.UINT32);
    expected.put("sint32", WireScalar.SINT_32);
    expected.put("fixed32", WireScalar.FIXED32);
    expected.put("sfixed32", WireScalar.FIXED32);
    expected.put("int64", WireScalar.INT64);
    expected.put("uint64", WireScalar.UINT64);
    expected.put("sint64", WireScalar.SINT_64);
    expected.put("fixed64", WireScalar.FIXED64);
    expected.put("sfixed64", WireScalar.FIXED64);
    expected.put("float", WireScalar.FLOAT);
    expected.put("double", WireScalar.DOUBLE);
    expected.put("bool", WireScalar.BOOL);
    expected.put("string", WireScalar.STRING);
    expected.put("bytes", WireScalar.BYTES);
    assertEquals(PROTO_SCALAR_NAMES, expected.keySet());
    expected.forEach((name, wire) -> assertEquals(wire, ProtoScalar.of(name).wire(), name));
  }

  @Test
  void theSignedFixedScalarsKeepTheirNameAndCollapseOnTheWire() {
    assertEquals("sfixed32", ProtoScalar.SFIXED32.protoName());
    assertEquals(WireScalar.FIXED32, ProtoScalar.SFIXED32.wire());
    assertEquals("sfixed64", ProtoScalar.SFIXED64.protoName());
    assertEquals(WireScalar.FIXED64, ProtoScalar.SFIXED64.wire());
  }

  @Test
  void ofRejectsAnUnknownName() {
    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> ProtoScalar.of("int128"));
    assertEquals("unknown scalar type int128", e.getMessage());
  }

  @Test
  void ofRejectsTheEnumConstantSpelling() {
    assertThrows(IllegalStateException.class, () -> ProtoScalar.of("INT32"));
  }
}
