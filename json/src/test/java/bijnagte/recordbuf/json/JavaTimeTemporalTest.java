package bijnagte.recordbuf.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.json.JsonMapper;

/** Timestamps and durations are ISO 8601 text in both directions, through a plain mapper. */
class JavaTimeTemporalTest {

  /** The shape of a generated record. */
  private record Probe(
      @JsonSerialize(using = JavaTimeTemporal.InstantIsoSerializer.class)
          @JsonDeserialize(using = JavaTimeTemporal.InstantIsoDeserializer.class)
          @Nullable Instant at,
      @JsonSerialize(using = JavaTimeTemporal.DurationIsoSerializer.class)
          @JsonDeserialize(using = JavaTimeTemporal.DurationIsoDeserializer.class)
          @Nullable Duration span) {}

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @Test
  void bothAreIsoText() {
    Probe probe = new Probe(Instant.ofEpochSecond(-1, 500_000_000), Duration.ofMillis(-1500));

    String json = MAPPER.writeValueAsString(probe);

    assertEquals("{\"at\":\"1969-12-31T23:59:59.500Z\",\"span\":\"PT-1.5S\"}", json);
    assertEquals(probe, MAPPER.readValue(json, Probe.class));
  }

  @Test
  void aTimestampMayHaveAnOffset() {
    assertEquals(
        Instant.parse("2026-01-01T00:00:00Z"),
        MAPPER.readValue("{\"at\":\"2026-01-01T01:00:00+01:00\"}", Probe.class).at());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"at\":1}",
        "{\"at\":1.5}",
        "{\"at\":true}",
        "{\"at\":{\"seconds\":\"1\",\"nanos\":2}}",
        "{\"at\":\"yesterday\"}",
        "{\"span\":1}",
        "{\"span\":\"1.5s\"}",
        "{\"span\":\"1.5S\"}",
        "{\"span\":{\"seconds\":\"1\",\"nanos\":2}}",
        "{\"span\":[\"PT1S\"]}"
      })
  void nothingElseReads(String json) {
    assertThrows(DatabindException.class, () -> MAPPER.readValue(json, Probe.class));
  }
}
