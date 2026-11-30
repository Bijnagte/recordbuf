package bijnagte.recordbuf.runtime.format;

/**
 * The fallback {@link Format} for any {@code enum} type: the constant's {@link Enum#name()} out,
 * {@link Enum#valueOf} in. Matching is exact and case-sensitive; an unknown name (the empty string
 * included) throws {@link IllegalArgumentException}. {@link FormatRegistry} creates one on a lookup
 * miss for an enum type, so {@code java.time.DayOfWeek}, {@code java.time.Month} and an
 * application's own enums need no registration.
 */
final class EnumFormat<E extends Enum<E>> implements Format<E> {

  private final Class<E> type;

  EnumFormat(Class<E> type) {
    this.type = type;
  }

  @Override
  public Class<E> type() {
    return type;
  }

  @Override
  public String format(E value) {
    return value.name();
  }

  @Override
  public E parse(String text) {
    return Enum.valueOf(type, text);
  }
}
