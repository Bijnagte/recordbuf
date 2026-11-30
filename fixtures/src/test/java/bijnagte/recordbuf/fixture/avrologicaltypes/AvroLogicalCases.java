package bijnagte.recordbuf.fixture.avrologicaltypes;

import bijnagte.recordbuf.fixture.avrologicaltypes.rec.LogicalFields;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * The golden cases of family {@code avrologicaltypes}: format fields on a file that takes the
 * {@code recordbuf.avro_logical_types} default (on). The wire, proto3 JSON and Jackson carry the
 * format's string as ever; only the Avro goldens differ from a plain format field, holding {@code
 * date}, {@code time-micros}, {@code local-timestamp-micros}, {@code timestamp-micros} and {@code
 * uuid} values. The controls stay strings in Avro.
 */
public final class AvroLogicalCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "avrologicaltypes";

  @Override
  public List<GoldenCase> cases() {
    return List.of(
        build(jacksonLossless(FAMILY, "populated", populated())),
        build(jacksonLossless(FAMILY, "absent", LogicalFields.builder().build())),
        build(jacksonLossless(FAMILY, "oneof_uuid", oneofUuid())));
  }

  private static LogicalFields populated() {
    return LogicalFields.builder()
        .day(LocalDate.of(2020, 2, 29))
        .time(LocalTime.of(10, 15, 30, 250_000_000))
        .dateTime(LocalDateTime.of(2020, 1, 1, 10, 15, 30, 123_456_000))
        .instant(Instant.parse("2020-01-01T10:15:30.123456Z"))
        .uid(UUID.fromString("9b2f3c1e-4d5a-7f60-8e9b-1c2d3e4f5a6b"))
        .offset(OffsetDateTime.of(2020, 1, 1, 10, 15, 0, 0, ZoneOffset.ofHours(1)))
        .days(List.of(LocalDate.of(2020, 1, 1), LocalDate.of(2021, 12, 31)))
        .label("plain")
        .build();
  }

  private static LogicalFields oneofUuid() {
    return LogicalFields.builder()
        .owner(
            new LogicalFields.Owner.OwnerUidValue(
                UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e")))
        .build();
  }
}
