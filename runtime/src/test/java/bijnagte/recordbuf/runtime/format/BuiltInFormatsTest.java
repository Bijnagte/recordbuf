package bijnagte.recordbuf.runtime.format;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.Charset;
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
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The strict JDK-type formats and the enum fallback, resolved through {@link FormatRegistry}. */
class BuiltInFormatsTest {

  private static <T> String render(Class<T> type, T value) {
    return FormatRegistry.format(type).format(value);
  }

  private static <T> T parse(Class<T> type, String text) {
    return FormatRegistry.format(type).parse(text);
  }

  private static <T> void roundTrips(Class<T> type, T value, String text) {
    assertEquals(text, render(type, value));
    assertEquals(value, parse(type, text));
  }

  private static void rejects(Class<?> type, String... texts) {
    for (String text : texts) {
      assertThrows(
          RuntimeException.class, () -> parse(type, text), type.getSimpleName() + " " + text);
    }
  }

  // --- enums ---

  @Test
  void enumsResolveWithoutRegistration() {
    roundTrips(DayOfWeek.class, DayOfWeek.MONDAY, "MONDAY");
    roundTrips(Month.class, Month.DECEMBER, "DECEMBER");
    roundTrips(TimeUnit.class, TimeUnit.SECONDS, "SECONDS");
    rejects(DayOfWeek.class, "monday", "FUNDAY", "");
  }

  @Test
  void enumFormatIsCachedAndOverridable() {
    assertEquals(FormatRegistry.format(Month.class), FormatRegistry.format(Month.class));
    Format<Month> custom = Format.of(Month.class, s -> Month.JANUARY, m -> "x");
    FormatRegistry.register(Month.class, custom);
    try {
      assertEquals("x", render(Month.class, Month.MAY));
    } finally {
      FormatRegistry.register(Month.class, new EnumFormat<>(Month.class));
    }
  }

  @Test
  void factoryBuildsAFormat() {
    Format<StringBuilder> f = Format.of(StringBuilder.class, StringBuilder::new, Object::toString);
    assertEquals(StringBuilder.class, f.type());
    assertEquals("a", f.format(f.parse("a")));
  }

  // --- numbers ---

  @Test
  void bigDecimalKeepsScaleAndIsStrict() {
    roundTrips(BigDecimal.class, new BigDecimal("1.50"), "1.50");
    roundTrips(BigDecimal.class, new BigDecimal("1E+3"), "1E+3");
    roundTrips(BigDecimal.class, new BigDecimal("0.00"), "0.00");
    String forty = "1".repeat(40) + ".25";
    roundTrips(BigDecimal.class, new BigDecimal(forty), forty);
    assertNotEquals(new BigDecimal("1.5"), parse(BigDecimal.class, "1.50"));
    rejects(
        BigDecimal.class,
        "+1",
        "1,5",
        "\u0661\u0662\u0663",
        "NaN",
        "",
        ".5",
        "5.",
        "1e",
        "9".repeat(BuiltInFormats.MAX_CHARS + 1));
  }

  @Test
  void bigIntegerIsStrict() {
    String big = "9".repeat(60);
    roundTrips(BigInteger.class, new BigInteger(big), big);
    roundTrips(BigInteger.class, BigInteger.valueOf(-7), "-7");
    rejects(
        BigInteger.class,
        "+5",
        "0x1f",
        "1.0",
        "",
        "-",
        "\u0661",
        "9".repeat(BuiltInFormats.MAX_CHARS + 1));
  }

  // --- text ---

  @Test
  void localeIsStrictBcp47() {
    roundTrips(Locale.class, Locale.forLanguageTag("nl-NL"), "nl-NL");
    roundTrips(Locale.class, Locale.forLanguageTag("zh-Hant-TW"), "zh-Hant-TW");
    roundTrips(Locale.class, Locale.ROOT, "und");
    rejects(Locale.class, "not_a_locale", "nl_NL", "x", "");
  }

  @Test
  void currencyAndCharset() {
    roundTrips(Currency.class, Currency.getInstance("EUR"), "EUR");
    rejects(Currency.class, "XXY", "eur", "");
    roundTrips(Charset.class, StandardCharsets.UTF_8, "UTF-8");
    assertEquals(StandardCharsets.UTF_8, parse(Charset.class, "utf8"));
    rejects(Charset.class, "no-such-charset", "");
  }

  @Test
  void patternCarriesTheExpressionOnly() {
    Pattern p = parse(Pattern.class, "^a+$");
    assertEquals("^a+$", render(Pattern.class, p));
    assertEquals("^a+$", render(Pattern.class, Pattern.compile("^a+$", Pattern.CASE_INSENSITIVE)));
    rejects(Pattern.class, "(", "", "x".repeat(BuiltInFormats.MAX_CHARS + 1));
  }

  @Test
  void deeplyNestedPatternFailsAsAnIllegalArgument() {
    String nested = "(".repeat(2000) + "a" + ")".repeat(2000);
    // Whether the JDK overflows or copes, the format never lets a StackOverflowError escape.
    try {
      parse(Pattern.class, nested);
    } catch (IllegalArgumentException expected) {
      // fine
    }
  }

  // --- zones ---

  @Test
  void zones() {
    roundTrips(ZoneId.class, ZoneId.of("Europe/Amsterdam"), "Europe/Amsterdam");
    roundTrips(ZoneId.class, ZoneId.of("+01:00"), "+01:00");
    rejects(ZoneId.class, "Mars/Base", "");
    roundTrips(ZoneOffset.class, ZoneOffset.ofHoursMinutes(5, 30), "+05:30");
    roundTrips(ZoneOffset.class, ZoneOffset.UTC, "Z");
    rejects(ZoneOffset.class, "+25:00", "");
    roundTrips(TimeZone.class, TimeZone.getTimeZone("Europe/Amsterdam"), "Europe/Amsterdam");
    assertEquals("GMT+01:00", TimeZone.getTimeZone(ZoneId.of("GMT+1")).getID());
    assertTrue(parse(TimeZone.class, "GMT+1") != null);
    rejects(TimeZone.class, "Mars/Base", "");
  }

  // --- java.time ---

  @Test
  void localTimeAlwaysPrintsSeconds() {
    assertEquals("10:15:00", render(LocalTime.class, LocalTime.of(10, 15)));
    assertEquals(LocalTime.of(10, 15), parse(LocalTime.class, "10:15"));
    roundTrips(LocalTime.class, LocalTime.of(10, 15, 30, 500_000_000), "10:15:30.5");
    rejects(LocalTime.class, "25:00", "");
  }

  @Test
  void localDate() {
    roundTrips(LocalDate.class, LocalDate.of(2020, 2, 29), "2020-02-29");
    roundTrips(LocalDate.class, LocalDate.of(10000, 1, 1), "+10000-01-01");
    roundTrips(LocalDate.class, LocalDate.of(-5, 1, 1), "-0005-01-01");
    rejects(LocalDate.class, "2020-02-30", "2020-1-1", "");
  }

  @Test
  void dateTimes() {
    roundTrips(LocalDateTime.class, LocalDateTime.of(2020, 1, 1, 10, 15), "2020-01-01T10:15:00");
    roundTrips(
        OffsetDateTime.class,
        OffsetDateTime.of(2020, 1, 1, 10, 15, 0, 0, ZoneOffset.ofHours(1)),
        "2020-01-01T10:15:00+01:00");
    rejects(OffsetDateTime.class, "2020-01-01T10:15:00", "");
    roundTrips(Instant.class, Instant.parse("2020-01-01T10:15:30Z"), "2020-01-01T10:15:30Z");
    ZonedDateTime overlap =
        ZonedDateTime.of(2020, 10, 25, 2, 30, 0, 0, ZoneId.of("Europe/Paris"))
            .withLaterOffsetAtOverlap();
    ZonedDateTime back = parse(ZonedDateTime.class, render(ZonedDateTime.class, overlap));
    assertEquals(overlap, back);
    assertEquals(overlap.getOffset(), back.getOffset());
    rejects(ZonedDateTime.class, "nope", "");
    rejects(LocalDateTime.class, "2020-01-01", "");
    rejects(Instant.class, "2020-01-01T10:15:30", "");
  }

  @Test
  void durationsAndPartials() {
    roundTrips(Duration.class, Duration.ofMinutes(90), "PT1H30M");
    roundTrips(Duration.class, Duration.ofSeconds(-1, 500_000_000), "PT-0.5S");
    roundTrips(Period.class, Period.of(1, 2, 3), "P1Y2M3D");
    roundTrips(Year.class, Year.of(2020), "2020");
    roundTrips(YearMonth.class, YearMonth.of(2020, 2), "2020-02");
    roundTrips(MonthDay.class, MonthDay.of(12, 3), "--12-03");
    rejects(Duration.class, "1h", "");
    rejects(Period.class, "1Y", "");
    rejects(Year.class, "twenty", "");
    rejects(YearMonth.class, "2020-13", "");
    rejects(MonthDay.class, "12-03", "");
  }
}
