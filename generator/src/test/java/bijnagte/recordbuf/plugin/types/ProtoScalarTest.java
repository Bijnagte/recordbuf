package bijnagte.recordbuf.plugin.types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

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

  /** {@code WireScalar.forType} has no {@code sfixed64} row; it is covered on its own below. */
  @Test
  void wireMatchesWireScalarForTypeWhereItKnowsTheName() {
    for (String name : PROTO_SCALAR_NAMES) {
      if (name.equals("sfixed64")) continue;
      assertEquals(WireScalar.forType(name), ProtoScalar.of(name).wire(), name);
    }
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
