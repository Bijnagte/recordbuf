package bijnagte.recordbuf.json;

import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

/**
 * The Jackson key serializer of a {@code recordbuf.key_java_type} map: the key renders as its
 * canonical string form through the runtime {@code FormatRegistry}, written as the JSON property
 * name. Contextual like its pair {@link FormatKeyDeserializer}: the key type is captured from the
 * map property's declared {@code Map<K, V>}, so this one class covers every typed map key. The
 * generated record attaches it with {@code keyUsing} — no per-field class is generated.
 */
public final class FormatKeySerializer extends ValueSerializer<Object> {
  @Nullable private final Class<?> keyType;

  /** Creates the serializer; {@link #createContextual} resolves the declared key type. */
  public FormatKeySerializer() {
    this(null);
  }

  private FormatKeySerializer(@Nullable Class<?> keyType) {
    this.keyType = keyType;
  }

  @Override
  public ValueSerializer<?> createContextual(
      SerializationContext serializers, BeanProperty property) {
    Class<?> resolved = JsonFormatField.resolveKey(property);
    return resolved == null ? this : new FormatKeySerializer(resolved);
  }

  @Override
  public void serialize(Object value, JsonGenerator gen, SerializationContext serializers)
      throws JacksonException {
    Class<?> type = keyType;
    if (type == null) {
      throw new IllegalStateException(
          "FormatKeySerializer requires a map-property context to resolve the key's declared type");
    }
    gen.writeName(JsonFormatField.render(type, value));
  }
}
