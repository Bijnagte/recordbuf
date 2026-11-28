package bijnagte.recordbuf.json;

import java.util.List;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

/**
 * The Jackson serializer of a {@code recordbuf.java_type} format field: the field's declared Java
 * value renders as its canonical string form through the runtime {@code FormatRegistry} — a {@code
 * List<T>} field as a JSON array of its elements' forms. Contextual like its pair {@link
 * FormatDeserializer}: the declared type is captured from the field's bean-property context, so
 * these two classes cover every format field regardless of its named type. The generated record
 * attaches this class to each format component — no per-field class is generated.
 */
public final class FormatSerializer extends ValueSerializer<Object> {
  @Nullable private final Class<?> type;
  @Nullable private final Class<?> elementType;

  /** Creates the serializer; {@link #createContextual} resolves the declared type. */
  public FormatSerializer() {
    this(null, null);
  }

  private FormatSerializer(@Nullable Class<?> type, @Nullable Class<?> elementType) {
    this.type = type;
    this.elementType = elementType;
  }

  @Override
  public ValueSerializer<?> createContextual(
      SerializationContext serializers, BeanProperty property) {
    JsonFormatField.Context c = JsonFormatField.resolveProperty(property);
    return c.type() == null ? this : new FormatSerializer(c.type(), c.elementType());
  }

  @Override
  public void serialize(Object value, JsonGenerator gen, SerializationContext serializers)
      throws JacksonException {
    Class<?> type = requireType();
    if (type == List.class) {
      Class<?> element = requireElementType();
      gen.writeStartArray();
      for (Object v : (List<?>) value) {
        gen.writeString(JsonFormatField.render(element, v));
      }
      gen.writeEndArray();
      return;
    }
    gen.writeString(JsonFormatField.render(type, value));
  }

  private Class<?> requireType() {
    if (type == null) {
      throw new IllegalStateException(NO_CONTEXT);
    }
    return type;
  }

  private Class<?> requireElementType() {
    if (elementType == null) {
      throw new IllegalStateException(NO_CONTEXT);
    }
    return elementType;
  }

  private static final String NO_CONTEXT =
      "FormatSerializer requires a bean-property context to resolve the field's declared type";
}
