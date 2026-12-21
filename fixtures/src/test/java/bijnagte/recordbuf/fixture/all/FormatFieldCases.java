package bijnagte.recordbuf.fixture.all;

import bijnagte.recordbuf.fixture.all.rec.Formatted;
import bijnagte.recordbuf.fixture.all.rec.JdkTemporals;
import bijnagte.recordbuf.fixture.all.rec.JdkValues;
import bijnagte.recordbuf.fixture.all.rec.MapFormatted;
import bijnagte.recordbuf.fixture.all.rec.Part;
import bijnagte.recordbuf.fixture.all.rec.RepeatedFormatted;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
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
 * The golden cases of the all-cases format-field theme: the {@code java_type} fields of {@link
 * Formatted}, {@link RepeatedFormatted}, {@link MapFormatted}, {@link JdkValues} and {@link
 * JdkTemporals}, with the Avro logical types on (their default). They mirror the family {@code
 * javatype} (whose file turns the logical types off, so it stays) and replace the family {@code
 * avrologicaltypes}, with the same values. Instants and times carry whole microseconds, which the
 * logical types keep.
 */
public final class FormatFieldCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "all-format-fields";

  private static final UUID ID = UUID.fromString("9b2f3c1e-4d5a-7f60-8e9b-1c2d3e4f5a6b");

  @Override
  public List<GoldenCase> cases() {
    return List.of(
        build(jacksonLossless(FAMILY, "formatted-populated", formattedPopulated())),
        build(jacksonLossless(FAMILY, "formatted-absent", Formatted.builder().build())),
        build(
            jacksonLossless(
                FAMILY,
                "formatted-owner-uuid",
                Formatted.builder()
                    .owner(
                        new Formatted.Owner.OwnerUidValue(
                            UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e")))
                    .build())),
        build(jacksonLossless(FAMILY, "repeated-populated", repeatedPopulated())),
        build(jacksonLossless(FAMILY, "repeated-absent", RepeatedFormatted.builder().build())),
        build(jacksonLossless(FAMILY, "map-populated", mapPopulated())),
        build(jacksonLossless(FAMILY, "map-absent", MapFormatted.builder().build())),
        build(jacksonLossless(FAMILY, "jdk-values-populated", jdkValuesPopulated())),
        build(jacksonLossless(FAMILY, "jdk-values-oneof-note", jdkValuesOneofNote())),
        build(jacksonLossless(FAMILY, "jdk-values-absent", JdkValues.builder().build())),
        build(jacksonLossless(FAMILY, "jdk-temporal-populated", jdkTemporalPopulated())),
        build(jacksonLossless(FAMILY, "jdk-temporal-absent", JdkTemporals.builder().build())));
  }

  private static Formatted formattedPopulated() {
    return Formatted.builder()
        .uid(ID)
        .ref(URI.create("https://example.com/pets/42"))
        .token(Ulid.from("01ARZ3NDEKTSV4RRFFQ69G5FAV"))
        .label("plain string control")
        .contact(new Formatted.Contact.HomepageValue(URI.create("https://example.com/home")))
        .build();
  }

  private static RepeatedFormatted repeatedPopulated() {
    return RepeatedFormatted.builder()
        .links(
            List.of(
                URI.create("https://example.com/pets/42"),
                URI.create("https://example.com/pets/43")))
        .tokens(
            List.of(
                Ulid.from("01ARZ3NDEKTSV4RRFFQ69G5FAV"), Ulid.from("01ARZ3NDEKTSV4RRFFQ69G5FBW")))
        .days(List.of(LocalDate.of(2020, 1, 1), LocalDate.of(2021, 12, 31)))
        .build();
  }

  private static MapFormatted mapPopulated() {
    return MapFormatted.builder()
        .byUid(Map.of(ID, "first"))
        .links(Map.of("home", URI.create("https://example.com/home")))
        .tokens(Map.of(ID, Ulid.from("01ARZ3NDEKTSV4RRFFQ69G5FAV")))
        .byIdPart(Map.of(ID, Part.builder().id(1).name("named").build()))
        .plain(Map.of("k", "v"))
        .build();
  }

  private static JdkValues jdkValuesPopulated() {
    return JdkValues.builder()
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
        .anchor(new JdkValues.Anchor.AnchorDayValue(DayOfWeek.FRIDAY))
        .months(List.of(Month.JANUARY, Month.JULY))
        .zones(List.of(ZoneId.of("UTC"), ZoneId.of("+01:00")))
        .build();
  }

  private static JdkValues jdkValuesOneofNote() {
    return JdkValues.builder()
        .weekday(DayOfWeek.SUNDAY)
        .anchor(new JdkValues.Anchor.AnchorNoteValue("a note"))
        .build();
  }

  private static JdkTemporals jdkTemporalPopulated() {
    return JdkTemporals.builder()
        .date(LocalDate.of(2020, 2, 29))
        .time(LocalTime.of(10, 15, 30, 250_000_000))
        .dateTime(LocalDateTime.of(2020, 1, 1, 10, 15, 30, 123_456_000))
        .offsetDateTime(OffsetDateTime.of(2020, 1, 1, 10, 15, 0, 0, ZoneOffset.ofHours(1)))
        .zonedDateTime(ZonedDateTime.of(2020, 7, 1, 12, 0, 0, 0, ZoneId.of("Europe/Paris")))
        .instant(Instant.parse("2020-01-01T10:15:30.123456Z"))
        .span(Duration.ofMinutes(90))
        .period(Period.of(1, 2, 3))
        .year(Year.of(2020))
        .yearMonth(YearMonth.of(2020, 2))
        .monthDay(MonthDay.of(12, 3))
        .build();
  }
}
