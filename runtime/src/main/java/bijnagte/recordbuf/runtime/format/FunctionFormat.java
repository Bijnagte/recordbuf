package bijnagte.recordbuf.runtime.format;

import java.util.function.Function;

/** A {@link Format} assembled from a parser and a renderer; see {@link Format#of}. */
final class FunctionFormat<T> implements Format<T> {

  private final Class<T> type;
  private final Function<String, T> parser;
  private final Function<T, String> renderer;

  FunctionFormat(Class<T> type, Function<String, T> parser, Function<T, String> renderer) {
    this.type = type;
    this.parser = parser;
    this.renderer = renderer;
  }

  @Override
  public Class<T> type() {
    return type;
  }

  @Override
  public String format(T value) {
    return renderer.apply(value);
  }

  @Override
  public T parse(String text) {
    return parser.apply(text);
  }
}
