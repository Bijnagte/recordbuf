package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.fixture.golden.GoldenAssertions;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import java.util.HexFormat;
import org.apache.avro.SchemaFormatter;
import org.apache.avro.SchemaNormalization;
import org.junit.jupiter.api.Test;

/**
 * Avro canonical form of the generated schema of {@link DynamicsAvro}, which carries every dynamic
 * well-known type as the shared envelope record: the Parsing Canonical Form equals the committed
 * {@code golden/avro-schema/dynamics-canonical-schema.json} (compared as a normalized JSON tree),
 * and its {@code SHA-256} fingerprint equals {@code dynamics-canonical-fingerprint.txt}. Avro
 * defines canonical forms for schemas only, so these are standalone schema checks, not golden
 * cases. The same schema comes out of the direct wrappers and the native {@code SpecificCompiler}
 * classes, so the test runs in both modules.
 */
class AllCasesAvroSchemaTest {

  private static final String SCHEMA_FAMILY = "avro-schema";

  @Test
  void canonicalSchemaMatchesCommittedGolden() {
    String actual = SchemaFormatter.getInstance("canonical").format(DynamicsAvro.SCHEMA$);
    String expected =
        GoldenStore.classpath().loadText(SCHEMA_FAMILY, "dynamics-canonical-schema", "json");
    GoldenAssertions.assertJsonMatches(
        expected,
        actual,
        GoldenStore.classpath().path(SCHEMA_FAMILY, "dynamics-canonical-schema", "json"));
  }

  @Test
  void canonicalFingerprintMatchesCommittedGolden() throws Exception {
    byte[] digest = SchemaNormalization.parsingFingerprint("SHA-256", DynamicsAvro.SCHEMA$);
    String actual = HexFormat.of().formatHex(digest);
    String path =
        GoldenStore.classpath().path(SCHEMA_FAMILY, "dynamics-canonical-fingerprint", "txt");
    String expected =
        GoldenStore.classpath()
            .loadText(SCHEMA_FAMILY, "dynamics-canonical-fingerprint", "txt")
            .trim();
    assertEquals(expected, actual, () -> "fingerprint differs from " + path);
  }
}
