package bijnagte.recordbuf.runtime.format;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.Charset;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * The strict, built-in {@link Format}s for common JDK types, seeded into {@link FormatRegistry}
 * before {@link java.util.ServiceLoader} discovery so a provider can override any of them.
 *
 * <p>Every parse is strict: malformed input, the empty string included, throws a {@link
 * RuntimeException}. None falls back to a default (the root locale, GMT, zero). The temporal forms
 * render through the ISO formatters, which always print seconds, so they stay valid for strict ISO
 * 8601 and RFC 3339 consumers; the short forms ({@code 10:15}) are still accepted on input.
 */
final class BuiltInFormats {

  /**
   * The most characters a number or a regular expression may have on parse. {@link BigInteger}
   * parsing is quadratic in its digits and {@link Pattern} compilation recurses per group, so an
   * unbounded string is a cheap way to burn CPU or stack from a small message.
   */
  static final int MAX_CHARS = 4096;

  private static final Pattern INTEGER = Pattern.compile("-?[0-9]+");
  private static final Pattern DECIMAL = Pattern.compile("-?[0-9]+(\\.[0-9]+)?([eE][+-]?[0-9]+)?");

  private BuiltInFormats() {}

  /** Every built-in format. */
  static List<Format<?>> all() {
    return List.of(
        // numbers and text
        Format.of(
            BigInteger.class,
            s -> number(s, INTEGER, "integer", BigInteger::new),
            Object::toString),
        Format.of(
            BigDecimal.class,
            s -> number(s, DECIMAL, "decimal", BigDecimal::new),
            Object::toString),
        Format.of(Locale.class, BuiltInFormats::locale, Locale::toLanguageTag),
        Format.of(Currency.class, Currency::getInstance, Currency::getCurrencyCode),
        Format.of(Charset.class, Charset::forName, Charset::name),
        Format.of(Pattern.class, BuiltInFormats::pattern, Pattern::pattern),
        // zones
        Format.of(ZoneId.class, ZoneId::of, ZoneId::getId),
        Format.of(ZoneOffset.class, ZoneOffset::of, ZoneOffset::getId),
        Format.of(
            TimeZone.class, s -> TimeZone.getTimeZone(ZoneId.of(s)), t -> t.toZoneId().getId()),
        // java.time
        Format.of(LocalDate.class, LocalDate::parse, DateTimeFormatter.ISO_LOCAL_DATE::format),
        Format.of(LocalTime.class, LocalTime::parse, DateTimeFormatter.ISO_LOCAL_TIME::format),
        Format.of(
            LocalDateTime.class,
            LocalDateTime::parse,
            DateTimeFormatter.ISO_LOCAL_DATE_TIME::format),
        Format.of(
            OffsetDateTime.class,
            OffsetDateTime::parse,
            DateTimeFormatter.ISO_OFFSET_DATE_TIME::format),
        Format.of(
            ZonedDateTime.class,
            ZonedDateTime::parse,
            DateTimeFormatter.ISO_ZONED_DATE_TIME::format),
        Format.of(Instant.class, Instant::parse, DateTimeFormatter.ISO_INSTANT::format),
        Format.of(Duration.class, Duration::parse, Duration::toString),
        Format.of(Period.class, Period::parse, Period::toString),
        Format.of(Year.class, Year::parse, Year::toString),
        Format.of(YearMonth.class, YearMonth::parse, YearMonth::toString),
        Format.of(MonthDay.class, MonthDay::parse, MonthDay::toString));
  }

  private static <T> T number(String text, Pattern grammar, String what, Function<String, T> ctor) {
    if (text.length() > MAX_CHARS) {
      throw new IllegalArgumentException(
          "not a well-formed " + what + ": longer than " + MAX_CHARS + " characters");
    }
    if (!grammar.matcher(text).matches()) {
      throw new IllegalArgumentException("not a well-formed " + what + ": \"" + text + "\"");
    }
    return ctor.apply(text);
  }

  private static Locale locale(String text) {
    if (text.isEmpty()) {
      // The builder would accept "" and hand back the root locale.
      throw new IllegalArgumentException("not a well-formed BCP 47 language tag: \"\"");
    }
    return new Locale.Builder().setLanguageTag(text).build();
  }

  private static Pattern pattern(String text) {
    if (text.isEmpty() || text.length() > MAX_CHARS) {
      throw new IllegalArgumentException(
          "not a usable regular expression: empty or longer than " + MAX_CHARS + " characters");
    }
    try {
      return Pattern.compile(text);
    } catch (StackOverflowError e) {
      throw new IllegalArgumentException("regular expression is nested too deeply", e);
    }
  }
}
