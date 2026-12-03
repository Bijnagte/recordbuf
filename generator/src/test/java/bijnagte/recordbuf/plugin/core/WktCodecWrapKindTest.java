package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.plugin.types.WellKnownType;
import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The {@code Wkt.Wrap} constant name of a wrapper WKT comes from its wire scalar. Before the
 * registry carried the wire scalar, this was a switch over the type URL with a {@code default ->
 * "INT32"} arm, logged as a latent finding in the refactor plan
 * (docs/plans/2026-12-01-001-refactor-wkt-registry-field-shape-codec-plan.md): an unknown short
 * name would have silently generated an INT32 wrap. The data now names the wire scalar, and a WKT
 * without one fails loudly.
 */
class WktCodecWrapKindTest {

  @Test
  void everyWrapperMapsToItsWireScalarName() {
    Map<WellKnownType, String> expected = new EnumMap<>(WellKnownType.class);
    expected.put(WellKnownType.BOOL_VALUE, "BOOL");
    expected.put(WellKnownType.INT32_VALUE, "INT32");
    expected.put(WellKnownType.UINT32_VALUE, "UINT32");
    expected.put(WellKnownType.INT64_VALUE, "INT64");
    expected.put(WellKnownType.UINT64_VALUE, "UINT64");
    expected.put(WellKnownType.FLOAT_VALUE, "FLOAT");
    expected.put(WellKnownType.DOUBLE_VALUE, "DOUBLE");
    expected.put(WellKnownType.STRING_VALUE, "STRING");
    expected.put(WellKnownType.BYTES_VALUE, "BYTES");
    for (Map.Entry<WellKnownType, String> e : expected.entrySet()) {
      assertEquals(e.getValue(), WktCodec.wrapKind(e.getKey()), e.getKey().name());
    }
  }

  @Test
  void aWktWithoutAWireScalarFailsLoudly() {
    NullPointerException ex =
        assertThrows(NullPointerException.class, () -> WktCodec.wrapKind(WellKnownType.TIMESTAMP));
    assertEquals("wrapper WKT has no wire scalar", ex.getMessage());
  }
}
