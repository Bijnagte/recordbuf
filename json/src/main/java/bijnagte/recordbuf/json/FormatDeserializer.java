package bijnagte.recordbuf.json;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * The Jackson deserializer of a {@code recordbuf.java_type} format field: the value parses from its
 * canonical string form through the runtime {@code FormatRegistry} — a {@code List<T>} field from a
 * JSON array of its elements' forms, element by element. Contextual like its pair {@link
 * FormatSerializer}: the declared type is captured from the field's bean-property context. A
 * present, unparseable string fails loud, wrapped in the context's string exception; a type with no
 * registered format fails loud naming the type (the registry's failure). JSON {@code null} keeps
 * Jackson's null handling (the record's compact constructor applies the field's presence default).
 */
public final class FormatDeserializer extends ValueDeserializer<Object> {
  @Nullable private final Class<?> type;
  @Nullable private final Class<?> elementType;

  /** Creates the deserializer; {@link #createContextual} resolves the declared type. */
  public FormatDeserializer() {
    this(null, null);
  }

  private FormatDeserializer(@Nullable Class<?> type, @Nullable Class<?> elementType) {
    this.type = type;
    this.elementType = elementType;
  }

  @Override
  public ValueDeserializer<?> createContextual(DeserializationContext ctxt, BeanProperty property) {
    JsonFormatField.Context c = JsonFormatField.resolveProperty(property);
    return c.type() == null ? this : new FormatDeserializer(c.type(), c.elementType());
  }

  @Override
  public Object deserialize(JsonParser p, DeserializationContext ctxt) throws JacksonException {
    Class<?> type = requireType();
    if (type == List.class) {
      Class<?> element = requireElementType();
      if (p.currentToken() != JsonToken.START_ARRAY) {
        return ctxt.handleUnexpectedToken(List.class, p);
      }
      List<Object> out = new ArrayList<>();
      while (p.nextToken() != JsonToken.END_ARRAY) {
        if (p.currentToken() != JsonToken.VALUE_STRING) {
          return ctxt.handleUnexpectedToken(element, p);
        }
        String text = p.getString();
        try {
          out.add(JsonFormatField.parse(element, text));
        } catch (RuntimeException e) {
          throw ctxt.weirdStringException(text, element, e.getMessage());
        }
      }
      return out;
    }
    if (!p.hasToken(JsonToken.VALUE_STRING)) {
      return ctxt.handleUnexpectedToken(type, p);
    }
    String text = p.getString();
    try {
      return JsonFormatField.parse(type, text);
    } catch (RuntimeException e) {
      throw ctxt.weirdStringException(text, type, e.getMessage());
    }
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
      "FormatDeserializer requires a bean-property context to resolve the field's declared type";
}
