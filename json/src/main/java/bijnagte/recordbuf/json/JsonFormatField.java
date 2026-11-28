package bijnagte.recordbuf.json;

import bijnagte.recordbuf.runtime.format.FormatRegistry;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.JavaType;

/**
 * Shared internals of {@link FormatSerializer} and {@link FormatDeserializer}: the resolution of a
 * format property's declared type from its bean-property context, and the render/parse of values
 * through the runtime {@link FormatRegistry}.
 */
final class JsonFormatField {

  private JsonFormatField() {}

  /** The resolved declaration of a format property: its type, and its element type when a list. */
  record Context(@Nullable Class<?> type, @Nullable Class<?> elementType) {
    static final Context NONE = new Context(null, null);
  }

  /**
   * The declared type of the property's value, with its element type when the property is a {@code
   * List}; the {@code NONE} constant when Jackson resolves a format (de)serializer outside a
   * property context.
   */
  static Context resolveProperty(@Nullable BeanProperty property) {
    if (property == null) {
      return Context.NONE;
    }
    JavaType t = property.getType();
    Class<?> raw = t.getRawClass();
    if (Map.class.isAssignableFrom(raw) && t.hasContentType()) {
      // A map property under contentUsing: the (de)serializer sees each value, so the declared
      // type is the map's value type.
      return new Context(t.getContentType().getRawClass(), null);
    }
    if (raw == List.class && t.hasContentType()) {
      return new Context(raw, t.getContentType().getRawClass());
    }
    return new Context(raw, null);
  }

  /**
   * The declared key type of a map property, or {@code null} outside a property context or on a
   * property that is not a map.
   */
  static @Nullable Class<?> resolveKey(@Nullable BeanProperty property) {
    if (property == null) {
      return null;
    }
    JavaType t = property.getType();
    return Map.class.isAssignableFrom(t.getRawClass()) && t.getKeyType() != null
        ? t.getKeyType().getRawClass()
        : null;
  }

  /** Renders {@code value} through the format registered for {@code type}. */
  static String render(Class<?> type, Object value) {
    @SuppressWarnings("unchecked")
    Class<Object> asObject = (Class<Object>) type;
    return FormatRegistry.format(asObject).format(value);
  }

  /** Parses {@code text} through the format registered for {@code type}. */
  static Object parse(Class<?> type, String text) {
    @SuppressWarnings("unchecked")
    Class<Object> asObject = (Class<Object>) type;
    return FormatRegistry.format(asObject).parse(text);
  }
}
