package bijnagte.recordbuf.plugin.avro;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** {@link AvroBridge} tests: the normalization of Avro's generated specific-record source. */
class AvroBridgeTest {

  @Test
  void conversionCallsAreSortedIntoLexicographicOrder() {
    // The order Avro's hash-set iteration produced (scrambled, neither schema nor lexicographic).
    String source =
        """
        package example.avro;

        public class ExampleAvro extends org.apache.avro.specific.SpecificRecordBase {
          private static final SpecificData MODEL$ = new SpecificData();
          static {
            MODEL$.addLogicalTypeConversion(new org.apache.avro.data.TimeConversions.DateConversion());
            MODEL$.addLogicalTypeConversion(new org.apache.avro.Conversions.UUIDConversion());
            MODEL$.addLogicalTypeConversion(new org.apache.avro.data.TimeConversions.TimestampMicrosConversion());
          }
        }\
        """;
    String expected =
        """
        package example.avro;

        public class ExampleAvro extends org.apache.avro.specific.SpecificRecordBase {
          private static final SpecificData MODEL$ = new SpecificData();
          static {
            MODEL$.addLogicalTypeConversion(new org.apache.avro.Conversions.UUIDConversion());
            MODEL$.addLogicalTypeConversion(new org.apache.avro.data.TimeConversions.DateConversion());
            MODEL$.addLogicalTypeConversion(new org.apache.avro.data.TimeConversions.TimestampMicrosConversion());
          }
        }\
        """;
    assertEquals(expected, AvroBridge.stableConversionOrder(source));
  }

  @Test
  void sourceWithoutConversionsIsUnchanged() {
    String source =
        """
        package example.avro;

        public class Plain {
        }
        """;
    assertEquals(source, AvroBridge.stableConversionOrder(source));
  }

  @Test
  void sortingIsIdempotent() {
    String source =
        """
        static {
          MODEL$.addLogicalTypeConversion(new org.apache.avro.data.TimeConversions.DateConversion());
          MODEL$.addLogicalTypeConversion(new org.apache.avro.Conversions.UUIDConversion());
        }\
        """;
    String once = AvroBridge.stableConversionOrder(source);
    assertEquals(once, AvroBridge.stableConversionOrder(once));
  }
}
