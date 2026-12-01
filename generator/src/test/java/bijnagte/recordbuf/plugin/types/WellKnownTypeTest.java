package bijnagte.recordbuf.plugin.types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.types.WellKnownTypes.Kind;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class WellKnownTypeTest {

  private static final Set<WellKnownType> STRUCTURED =
      EnumSet.of(
          WellKnownType.TIMESTAMP,
          WellKnownType.DURATION,
          WellKnownType.FIELD_MASK,
          WellKnownType.EMPTY);

  private static final Set<WellKnownType> NODE_TYPED =
      EnumSet.of(
          WellKnownType.STRUCT,
          WellKnownType.VALUE,
          WellKnownType.LIST_VALUE,
          WellKnownType.ANY,
          WellKnownType.NULL_VALUE);

  @Test
  void theRegistryHasTheEighteenProtobufWellKnownTypes() {
    assertEquals(18, WellKnownType.values().length);
  }

  @Test
  void everyConstantResolvesFromItsFqnWithAndWithoutALeadingSlash() {
    for (WellKnownType wkt : WellKnownType.values()) {
      assertSame(wkt, WellKnownTypes.resolve(wkt.fqn()), wkt.name());
      assertSame(wkt, WellKnownTypes.resolve("/" + wkt.fqn()), wkt.name());
    }
  }

  @Test
  void resolveReturnsNullForANonWellKnownTypeAndForNull() {
    assertNull(WellKnownTypes.resolve("com.example.Foo"));
    assertNull(WellKnownTypes.resolve("google.protobuf.Api"));
    assertNull(WellKnownTypes.resolve(null));
  }

  @Test
  void theSixNonProtobufWrapperRowsAreGone() {
    for (String name :
        new String[] {
          "SInt32Value",
          "Fixed32Value",
          "SFixed32Value",
          "SInt64Value",
          "Fixed64Value",
          "SFixed64Value"
        }) {
      assertNull(WellKnownTypes.resolve("google.protobuf." + name), name);
    }
  }

  @Test
  void structuredConstantsCarryTheRuntimeMethodNames() {
    assertMethods(WellKnownType.TIMESTAMP, "timestamp", "timestampSize", "writeTimestamp");
    assertEquals("parseTimestamp", WellKnownType.TIMESTAMP.parseMethod());
    assertMethods(WellKnownType.DURATION, "duration", "durationSize", "writeDuration");
    assertEquals("parseDuration", WellKnownType.DURATION.parseMethod());
    assertMethods(WellKnownType.FIELD_MASK, "fieldMask", "fieldMaskSize", "writeFieldMask");
    assertEquals("parseFieldMask", WellKnownType.FIELD_MASK.parseMethod());
    assertMethods(WellKnownType.EMPTY, "empty", "emptySize", "writeEmpty");
    assertEquals("parseEmpty", WellKnownType.EMPTY.parseMethod());
  }

  @Test
  void onlyStructuredConstantsHaveARuntimeStem() {
    for (WellKnownType wkt : WellKnownType.values()) {
      assertEquals(STRUCTURED.contains(wkt), wkt.runtimeStem() != null, wkt.name());
    }
  }

  @Test
  void wrapperConstantsHaveAWireScalarAndNoStem() {
    for (WellKnownType wkt : WellKnownType.values()) {
      boolean wrapper = wkt.kind() == Kind.WRAPPER || wkt.kind() == Kind.BYTES_WRAPPER;
      assertEquals(wrapper, wkt.wire() != null, wkt.name());
      if (wrapper) {
        assertNull(wkt.runtimeStem(), wkt.name());
        assertNull(wkt.writeMethod(), wkt.name());
        assertNotNull(wkt.javaType(), wkt.name());
      }
    }
  }

  @Test
  void nodeTypeIsSetExactlyForTheDynamicFamilyAndNullValue() {
    for (WellKnownType wkt : WellKnownType.values()) {
      assertEquals(NODE_TYPED.contains(wkt), wkt.nodeType() != null, wkt.name());
      assertEquals(wkt.nodeType(), WellKnownTypes.nodeType(wkt.fqn()), wkt.name());
    }
    assertNull(WellKnownTypes.nodeType("com.example.Foo"));
  }

  @Test
  void hasZeroDefaultIsTrueExactlyForTheStructuredConstants() {
    for (WellKnownType wkt : WellKnownType.values()) {
      assertEquals(STRUCTURED.contains(wkt), wkt.hasZeroDefault(), wkt.name());
      assertEquals(STRUCTURED.contains(wkt), wkt.zeroDefault() != null, wkt.name());
    }
  }

  @Test
  void dynamicConstantsAreTheOnesWithoutANativeType() {
    for (WellKnownType wkt : WellKnownType.values()) {
      assertEquals(NODE_TYPED.contains(wkt), wkt.isDynamic(), wkt.name());
      assertEquals(wkt.isDynamic(), wkt.javaType() == null, wkt.name());
    }
    assertFalse(WellKnownType.TIMESTAMP.isDynamic());
    assertTrue(WellKnownType.ANY.isDynamic());
  }

  private static void assertMethods(WellKnownType wkt, String encode, String size, String write) {
    assertEquals(encode, wkt.encodeMethod());
    assertEquals(size, wkt.sizeMethod());
    assertEquals(write, wkt.writeMethod());
  }
}
