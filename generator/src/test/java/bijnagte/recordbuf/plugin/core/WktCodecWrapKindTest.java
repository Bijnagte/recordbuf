package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.plugin.types.WellKnownType;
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
  void aWktWithoutAWireScalarFailsLoudly() {
    NullPointerException ex =
        assertThrows(NullPointerException.class, () -> WktCodec.wrapKind(WellKnownType.TIMESTAMP));
    assertEquals("wrapper WKT has no wire scalar", ex.getMessage());
  }
}
