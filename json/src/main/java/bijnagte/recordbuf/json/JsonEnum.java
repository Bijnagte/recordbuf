package bijnagte.recordbuf.json;

import bijnagte.recordbuf.runtime.ProtobufEnum;
import bijnagte.recordbuf.runtime.UnrecognizedEnum;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationConfig;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.deser.jdk.EnumDeserializer;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.introspect.AnnotatedClass;
import tools.jackson.databind.type.LogicalType;
import tools.jackson.databind.util.EnumResolver;

/** The JSON form of a generated enum: its constant's name, or on read also its number. */
public final class JsonEnum {

  private JsonEnum() {}

  /**
   * Reads a number as the constant with that number in the schema, as proto3 JSON does. Jackson
   * alone takes it for the constant's position. Everything else is read by Jackson's own enum
   * deserializer, with its settings.
   */
  public static final class Deserializer extends StdDeserializer<Object> {

    private final @Nullable ValueDeserializer<Object> byName;
    private final @Nullable BeanProperty property;

    /** For Jackson, which then asks for the deserializer of the enum at hand. */
    public Deserializer() {
      super(Enum.class);
      this.byName = null;
      this.property = null;
    }

    private Deserializer(
        Class<?> type, ValueDeserializer<Object> byName, @Nullable BeanProperty property) {
      super(type);
      this.byName = byName;
      this.property = property;
    }

    @Override
    @SuppressWarnings("unchecked") // An enum deserializer reads its enum as an Object.
    public ValueDeserializer<?> createContextual(
        DeserializationContext ctxt, @Nullable BeanProperty property) {
      DeserializationConfig config = ctxt.getConfig();
      AnnotatedClass type = ctxt.introspectClassAnnotations(ctxt.getContextualType());
      EnumDeserializer standard =
          new EnumDeserializer(
              EnumResolver.constructFor(config, type),
              config.isEnabled(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS),
              null,
              EnumResolver.constructUsingToString(config, type));
      return new Deserializer(
          type.getRawType(),
          (ValueDeserializer<Object>) standard.createContextual(ctxt, property),
          property);
    }

    @Override
    public @Nullable Object deserialize(JsonParser p, DeserializationContext ctxt) {
      Integer number = number(p, ctxt);
      if (number == null) {
        if (p.hasToken(JsonToken.VALUE_STRING)
            && ctxt.getAttribute(KeepUnknowns.READING) != null
            && !isKnown(p, ctxt)
            && keep(p, ctxt, p.getString())) {
          return absent();
        }
        return byName().deserialize(p, ctxt);
      }
      Class<?> type = handledType();
      for (Object constant : type.getEnumConstants()) {
        if (((ProtobufEnum) constant).getNumber() == number) {
          return constant;
        }
      }
      if (keep(p, ctxt, number)) {
        return absent();
      }
      return ctxt.isEnabled(EnumFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL)
          ? null
          : ctxt.handleWeirdNumberValue(type, number, "no constant has this number");
    }

    /** Whether Jackson's own deserializer has a constant for the name at hand. */
    private boolean isKnown(JsonParser p, DeserializationContext ctxt) {
      if (p.getString().isBlank()) {
        return true; // Not a name: the mapper's settings say what it is.
      }
      try {
        return byName().deserialize(p, ctxt) != null;
      } catch (InvalidFormatException e) {
        return false;
      }
    }

    @SuppressWarnings("unchecked") // The type is the enum this deserializer is for.
    private boolean keep(JsonParser p, DeserializationContext ctxt, Object value) {
      Class<? extends Enum<?>> type = (Class<? extends Enum<?>>) handledType();
      return KeepUnknowns.keep(
          p, ctxt, property, value, path -> new UnrecognizedEnum(path, value, type));
    }

    /** What a field holds in place of a value that is not known: its zero constant. */
    private Object absent() {
      Object[] constants = handledType().getEnumConstants();
      for (Object constant : constants) {
        if (((ProtobufEnum) constant).getNumber() == 0) {
          return constant;
        }
      }
      return constants[0];
    }

    /** The number at hand, also a quoted one; null for a name and when the mapper has a say. */
    private @Nullable Integer number(JsonParser p, DeserializationContext ctxt) {
      boolean quoted = p.hasToken(JsonToken.VALUE_STRING);
      if (!quoted && !p.hasToken(JsonToken.VALUE_NUMBER_INT)) {
        return null;
      }
      CoercionAction action =
          ctxt.findCoercionAction(LogicalType.Enum, handledType(), CoercionInputShape.Integer);
      if (action != CoercionAction.TryConvert
          || (quoted && !ctxt.isEnabled(MapperFeature.ALLOW_COERCION_OF_SCALARS))) {
        return null;
      }
      return quoted ? quotedNumber(p.getString()) : (Integer) p.getIntValue();
    }

    private static @Nullable Integer quotedNumber(String text) {
      if (text.isEmpty() || !(Character.isDigit(text.charAt(0)) || text.charAt(0) == '-')) {
        return null;
      }
      try {
        return Integer.valueOf(text);
      } catch (NumberFormatException e) {
        return null;
      }
    }

    private ValueDeserializer<Object> byName() {
      if (byName == null) {
        throw new IllegalStateException("JsonEnum.Deserializer was used without a type");
      }
      return byName;
    }

    @Override
    public LogicalType logicalType() {
      return LogicalType.Enum;
    }

    @Override
    public @Nullable Object getEmptyValue(DeserializationContext ctxt) {
      return byName().getEmptyValue(ctxt);
    }
  }
}
