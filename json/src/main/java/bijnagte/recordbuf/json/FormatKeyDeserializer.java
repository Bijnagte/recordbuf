package bijnagte.recordbuf.json;

import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.KeyDeserializer;
import tools.jackson.databind.deser.ContextualKeyDeserializer;

/**
 * The Jackson key deserializer of a {@code recordbuf.key_java_type} map: the JSON property name
 * parses into the key type through the runtime {@code FormatRegistry}. Contextual like its pair
 * {@link FormatKeySerializer}: the key type is captured from the map property's declared {@code
 * Map<K, V>}. A name that fails to parse fails loud, wrapped in the context's string exception; a
 * type with no registered format fails loud naming the type (the registry's failure). Two names
 * that parse to the same key collapse in the map, the later one winning.
 */
public final class FormatKeyDeserializer extends KeyDeserializer
    implements ContextualKeyDeserializer {
  @Nullable private final Class<?> keyType;

  /** Creates the deserializer; {@link #createContextual} resolves the declared key type. */
  public FormatKeyDeserializer() {
    this(null);
  }

  private FormatKeyDeserializer(@Nullable Class<?> keyType) {
    this.keyType = keyType;
  }

  @Override
  public KeyDeserializer createContextual(DeserializationContext ctxt, BeanProperty property) {
    Class<?> resolved = JsonFormatField.resolveKey(property);
    return resolved == null ? this : new FormatKeyDeserializer(resolved);
  }

  @Override
  public Object deserializeKey(String key, DeserializationContext ctxt) throws JacksonException {
    Class<?> type = keyType;
    if (type == null) {
      throw new IllegalStateException(
          "FormatKeyDeserializer requires a map-property context to resolve the key's declared"
              + " type");
    }
    try {
      return JsonFormatField.parse(type, key);
    } catch (RuntimeException e) {
      throw ctxt.weirdStringException(key, type, e.getMessage());
    }
  }
}
