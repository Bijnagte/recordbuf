package bijnagte.recordbuf.fixture.javatype;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.fixture.javatype.rec.FormatFields;
import bijnagte.recordbuf.fixture.javatype.rec.JdkTemporalFields;
import bijnagte.recordbuf.fixture.javatype.rec.JdkValueFields;
import bijnagte.recordbuf.fixture.javatype.rec.MapFormatFields;
import bijnagte.recordbuf.fixture.javatype.rec.MapValue;
import bijnagte.recordbuf.fixture.javatype.rec.RepeatedFormatFields;
import com.github.f4b6a3.ulid.Ulid;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Month;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;

/**
 * The golden cases of family {@code javatype}: a {@code java_type} format field holds its option's
 * Java type in the record while every surface (wire, proto3 JSON, Jackson, Avro) carries the
 * format's string form. The round trip is lossless in every applicable format, so a case simply
 * names its Jackson golden.
 */
public final class FormatCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "javatype";

  @Override
  public List<GoldenCase> cases() {
    return List.of(
        build(jacksonLossless(FAMILY, "populated", populated())),
        build(jacksonLossless(FAMILY, "absent", FormatFields.builder().build())),
        build(jacksonLossless(FAMILY, "repeated_populated", repeatedPopulated())),
        build(jacksonLossless(FAMILY, "repeated_absent", RepeatedFormatFields.builder().build())),
        build(jacksonLossless(FAMILY, "map_populated", mapPopulated())),
        build(jacksonLossless(FAMILY, "map_absent", MapFormatFields.builder().build())),
        build(jacksonLossless(FAMILY, "jdk_values_populated", jdkValuesPopulated())),
        build(jacksonLossless(FAMILY, "jdk_values_oneof_note", jdkValuesOneofNote())),
        build(jacksonLossless(FAMILY, "jdk_values_absent", JdkValueFields.builder().build())),
        build(jacksonLossless(FAMILY, "jdk_temporal_populated", jdkTemporalPopulated())),
        build(jacksonLossless(FAMILY, "jdk_temporal_absent", JdkTemporalFields.builder().build())));
  }

  /** Every built-in JDK value format set, an enum oneof member, and repeated enums and zones. */
  private static JdkValueFields jdkValuesPopulated() {
    return JdkValueFields.builder()
        .amount(new BigDecimal("12345678901234567890.50"))
        .serial(new BigInteger("-98765432109876543210"))
        .language(Locale.forLanguageTag("zh-Hant-TW"))
        .currency(Currency.getInstance("EUR"))
        .charset(StandardCharsets.UTF_8)
        .zone(ZoneId.of("Europe/Amsterdam"))
        .offset(ZoneOffset.ofHoursMinutes(5, 30))
        .legacyZone(TimeZone.getTimeZone("America/New_York"))
        .weekday(DayOfWeek.MONDAY)
        .month(Month.DECEMBER)
        .anchor(new JdkValueFields.Anchor.AnchorDayValue(DayOfWeek.FRIDAY))
        .months(List.of(Month.JANUARY, Month.JULY))
        .zones(List.of(ZoneId.of("UTC"), ZoneId.of("+01:00")))
        .build();
  }

  /** The oneof carries its plain-string sibling. */
  private static JdkValueFields jdkValuesOneofNote() {
    return JdkValueFields.builder()
        .weekday(DayOfWeek.SUNDAY)
        .anchor(new JdkValueFields.Anchor.AnchorNoteValue("a note"))
        .build();
  }

  /** Every built-in java.time format set. */
  private static JdkTemporalFields jdkTemporalPopulated() {
    return JdkTemporalFields.builder()
        .date(LocalDate.of(2020, 2, 29))
        .time(LocalTime.of(10, 15))
        .dateTime(LocalDateTime.of(2020, 1, 1, 10, 15, 30, 250_000_000))
        .offsetDateTime(OffsetDateTime.of(2020, 1, 1, 10, 15, 0, 0, ZoneOffset.ofHours(1)))
        .zonedDateTime(ZonedDateTime.of(2020, 7, 1, 12, 0, 0, 0, ZoneId.of("Europe/Paris")))
        .instant(Instant.parse("2020-01-01T10:15:30.123456789Z"))
        .span(Duration.ofMinutes(90))
        .period(Period.of(1, 2, 3))
        .year(Year.of(2020))
        .yearMonth(YearMonth.of(2020, 2))
        .monthDay(MonthDay.of(12, 3))
        .build();
  }

  /**
   * Every map set to a single entry (a golden's JSON member order is fixed, and a one-entry map has
   * no iteration order to vary).
   */
  private static MapFormatFields mapPopulated() {
    UUID id = UUID.fromString("9b2f3c1e-4d5a-7f60-8e9b-1c2d3e4f5a6b");
    return MapFormatFields.builder()
        .byUid(Map.of(id, "first"))
        .links(Map.of("home", URI.create("https://example.com/home")))
        .tokens(Map.of(id, Ulid.from("01ARZ3NDEKTSV4RRFFQ69G5FAV")))
        .byIdMsg(Map.of(id, MapValue.builder().name("named").build()))
        .plain(Map.of("k", "v"))
        .build();
  }

  /** Every format field set, plus the plain-string control and the oneof's format member. */
  private static FormatFields populated() {
    return FormatFields.builder()
        .uid(UUID.fromString("9b2f3c1e-4d5a-7f60-8e9b-1c2d3e4f5a6b"))
        .ref(URI.create("https://example.com/pets/42"))
        .token(Ulid.from("01ARZ3NDEKTSV4RRFFQ69G5FAV"))
        // dur (an AtomicInteger) has NO registered format: it stays absent in every case; the
        // registry-miss failure is exercised directly by FormatFieldTest.
        .label("plain string control")
        .contact(new FormatFields.Contact.HomepageValue(URI.create("https://example.com/home")))
        .build();
  }

  /** Every repeated format field set to more than one element. */
  private static RepeatedFormatFields repeatedPopulated() {
    return RepeatedFormatFields.builder()
        .links(
            List.of(
                URI.create("https://example.com/pets/42"),
                URI.create("https://example.com/pets/43")))
        .tokens(
            List.of(
                Ulid.from("01ARZ3NDEKTSV4RRFFQ69G5FAV"), Ulid.from("01ARZ3NDEKTSV4RRFFQ69G5FBW")))
        .build();
  }
}
