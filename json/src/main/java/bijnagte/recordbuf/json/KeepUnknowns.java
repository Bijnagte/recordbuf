package bijnagte.recordbuf.json;

import bijnagte.recordbuf.runtime.Unknown;
import bijnagte.recordbuf.runtime.UnknownChecks;
import bijnagte.recordbuf.runtime.Unknowns;
import bijnagte.recordbuf.runtime.Unknowns.Received;
import bijnagte.recordbuf.runtime.UnrecognizedEnum;
import bijnagte.recordbuf.runtime.UnrecognizedMember;
import bijnagte.recordbuf.runtime.validation.RecordPath;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.TokenStreamContext;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationConfig;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationConfig;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.deser.ValueDeserializerModifier;
import tools.jackson.databind.deser.std.DelegatingDeserializer;
import tools.jackson.databind.jsontype.TypeSerializer;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.ValueSerializerModifier;
import tools.jackson.databind.util.NameTransformer;
import tools.jackson.databind.util.TokenBuffer;

/**
 * The module of {@link RecordbufJsonModule#keepUnknowns}. While it reads a record it notes the enum
 * values and oneof members that {@link JsonEnum} and {@link JsonOneof} do not know, and gives them
 * to the record when that is complete. When it writes a record that has some, it puts them back in
 * their place.
 */
final class KeepUnknowns extends SimpleModule {

  private static final long serialVersionUID = 1L;

  /** The attribute of a read that holds the {@link Reading} of the innermost record. */
  static final Object READING = Reading.class;

  KeepUnknowns(Consumer<Unknown> handler) {
    super("RecordbufKeepUnknowns");
    setDeserializerModifier(
        new ValueDeserializerModifier() {
          @Override
          public ValueDeserializer<?> modifyDeserializer(
              DeserializationConfig config,
              BeanDescription.Supplier bean,
              ValueDeserializer<?> deserializer) {
            return UnknownChecks.class.isAssignableFrom(bean.getBeanClass())
                ? new RecordDeserializer(deserializer, handler)
                : deserializer;
          }
        });
    setSerializerModifier(
        new ValueSerializerModifier() {
          @Override
          @SuppressWarnings("unchecked") // The serializer of a record class.
          public ValueSerializer<?> modifySerializer(
              SerializationConfig config,
              BeanDescription.Supplier bean,
              ValueSerializer<?> serializer) {
            return UnknownChecks.class.isAssignableFrom(bean.getBeanClass())
                ? new RecordSerializer((ValueSerializer<Object>) serializer)
                : serializer;
          }
        });
  }

  /** The record being read, with the values found in it so far. */
  private record Reading(
      TokenStreamContext object,
      Received received,
      Consumer<Unknown> handler,
      @Nullable Reading outer) {}

  /** Whether the mapper keeps unknown values, asked while it reads a record. */
  static boolean isReading(DeserializationContext ctxt) {
    return ctxt.getAttribute(READING) != null;
  }

  /**
   * Notes the name of a oneof member that the schema does not have.
   *
   * @return whether the mapper keeps such names, and so the caller reads the oneof as not set
   */
  static boolean keepMember(
      JsonParser p,
      DeserializationContext ctxt,
      @Nullable BeanProperty property,
      String name,
      List<String> members) {
    Reading reading = (Reading) ctxt.getAttribute(READING);
    if (reading == null || property == null || !same(p.streamReadContext(), reading.object())) {
      return false;
    }
    reading.received().addMember(property.getName(), name);
    RecordPath path = path(p.streamReadContext(), reading);
    reading.handler().accept(new UnrecognizedMember(path, name, members, null));
    return true;
  }

  /**
   * Notes a value that {@code type} has no constant for.
   *
   * @param value the name, or the number as an {@code Integer}
   * @return whether the mapper keeps such values, and so the caller reads it as the default
   */
  static boolean keep(
      JsonParser p,
      DeserializationContext ctxt,
      @Nullable BeanProperty property,
      Class<? extends Enum<?>> type,
      Object value) {
    Reading reading = (Reading) ctxt.getAttribute(READING);
    if (reading == null || property == null) {
      return false;
    }
    TokenStreamContext at = p.streamReadContext();
    Received received = reading.received();
    if (same(at, reading.object())) {
      received.add(property.getName(), value);
    } else if (!same(at.getParent(), reading.object())) {
      return false; // Deeper than the value of a record's field can be.
    } else if (at.inArray()) {
      received.add(property.getName(), at.getCurrentIndex(), value);
    } else {
      received.add(property.getName(), at.currentName(), value);
    }
    reading.handler().accept(new UnrecognizedEnum(path(at, reading), value, type));
    return true;
  }

  /** The path of the value being read from the document's root, with JSON names. */
  private static RecordPath path(TokenStreamContext at, Reading innermost) {
    RecordPath path = RecordPath.root();
    Reading reading = innermost;
    TokenStreamContext c = at;
    while (c != null) {
      if (c.inRoot()) {
        if (reading == null) {
          break;
        }
        // An inline member of a oneof is read from a tree of its own, once its parent is complete.
        // Its properties are the parent's, so the path goes on from the object around that.
        c = reading.object().getParent();
        reading = reading.outer();
        continue;
      }
      TokenStreamContext owner = c.getParent();
      if (reading != null && same(c, reading.object())) {
        path = path.under(c.currentName());
        reading = reading.outer();
        c = owner;
      } else {
        // A list or map. Its index or key goes with the name of the property that has it.
        boolean isProperty = reading != null && same(owner, reading.object());
        String name = isProperty ? owner.currentName() : "";
        path =
            c.inArray()
                ? path.underIndex(name, c.getCurrentIndex())
                : path.underKey(name, c.currentName());
        c = isProperty ? owner.getParent() : owner;
        if (reading != null && isProperty) {
          reading = reading.outer();
        }
      }
    }
    return path;
  }

  /** Whether two contexts are the same object or array of the document; they have no equals. */
  @SuppressWarnings("ReferenceEquality")
  private static boolean same(@Nullable TokenStreamContext a, TokenStreamContext b) {
    return a == b;
  }

  private static final class RecordDeserializer extends DelegatingDeserializer {

    private final Consumer<Unknown> handler;

    RecordDeserializer(ValueDeserializer<?> record, Consumer<Unknown> handler) {
      super(record);
      this.handler = handler;
    }

    @Override
    protected ValueDeserializer<?> newDelegatingInstance(ValueDeserializer<?> newDelegatee) {
      return new RecordDeserializer(newDelegatee, handler);
    }

    @Override
    public @Nullable Object deserialize(JsonParser p, DeserializationContext ctxt) {
      if (!p.hasToken(JsonToken.START_OBJECT) && !p.hasToken(JsonToken.PROPERTY_NAME)) {
        return super.deserialize(p, ctxt);
      }
      Reading outer = (Reading) ctxt.getAttribute(READING);
      Received received = new Received();
      ctxt.setAttribute(READING, new Reading(p.streamReadContext(), received, handler, outer));
      Object value;
      try {
        value = super.deserialize(p, ctxt);
      } finally {
        ctxt.setAttribute(READING, outer);
      }
      if (received.isEmpty() || !(value instanceof UnknownChecks<?> record)) {
        return value;
      }
      try {
        Object kept = Unknowns.keep(record, received);
        // A record of a sealed message whose member has no known value is no longer that record.
        return handledType().isInstance(kept)
            ? kept
            : ctxt.reportInputMismatch(
                this, "%s has a value that is not known", handledType().getSimpleName());
      } catch (IllegalArgumentException e) {
        return ctxt.reportInputMismatch(this, "%s", e.getMessage());
      }
    }
  }

  private static final class RecordSerializer extends ValueSerializer<Object> {

    private final ValueSerializer<Object> record;

    /** Whether the record is an inline member of a oneof, whose place is known. */
    private final boolean inline;

    RecordSerializer(ValueSerializer<Object> record) {
      this(record, false);
    }

    private RecordSerializer(ValueSerializer<Object> record, boolean inline) {
      this.record = record;
      this.inline = inline;
    }

    @Override
    public void resolve(SerializationContext ctxt) {
      record.resolve(ctxt);
    }

    @Override
    @SuppressWarnings("unchecked") // Contextualization keeps the type.
    public ValueSerializer<?> createContextual(
        SerializationContext ctxt, @Nullable BeanProperty property) {
      ValueSerializer<?> contextual = ctxt.handleSecondaryContextualization(record, property);
      return new RecordSerializer(
          (ValueSerializer<Object>) contextual,
          property != null && property.getAnnotation(InlineOneof.Fields.class) != null);
    }

    @Override
    public Class<?> handledType() {
      return record.handledType();
    }

    /**
     * Without the unknown values when the app unwraps the record, because their place in the outer
     * object is the app's to say.
     */
    @Override
    public ValueSerializer<Object> unwrappingSerializer(NameTransformer transformer) {
      ValueSerializer<Object> unwrapping = record.unwrappingSerializer(transformer);
      return inline ? new InlineSerializer(record, unwrapping) : unwrapping;
    }

    /** Without the unknown values, as {@link #unwrappingSerializer}. */
    @Override
    public void serializeWithType(
        Object value, JsonGenerator gen, SerializationContext ctxt, TypeSerializer type) {
      record.serializeWithType(value, gen, ctxt, type);
    }

    @Override
    public boolean isEmpty(SerializationContext ctxt, Object value) {
      return record.isEmpty(ctxt, value);
    }

    @Override
    public void serialize(Object value, JsonGenerator gen, SerializationContext ctxt) {
      Map<String, Object> unknown = Unknowns.byJsonProperty((UnknownChecks<?>) value);
      if (unknown.isEmpty()) {
        record.serialize(value, gen, ctxt);
        return;
      }
      gen.writeStartObject(value);
      writeProperties(record, value, unknown, gen, ctxt);
      gen.writeEndObject();
    }

    /** Writes the properties of a record, with {@code unknown} in their place. */
    static void writeProperties(
        ValueSerializer<Object> record,
        Object value,
        Map<String, Object> unknown,
        JsonGenerator gen,
        SerializationContext ctxt) {
      TokenBuffer known = new TokenBuffer(ctxt, false);
      record.serialize(value, known, ctxt);
      try (JsonParser p = known.asParser()) {
        p.nextToken();
        while (p.nextToken() == JsonToken.PROPERTY_NAME) {
          String name = p.currentName();
          p.nextToken();
          gen.writeName(name);
          Object replacement = unknown.remove(name);
          if (replacement == null) {
            gen.copyCurrentStructure(p);
          } else {
            write(replacement, p, gen);
          }
        }
        // A field or oneof that is not set has no property yet.
        unknown.forEach((name, replacement) -> {
          gen.writeName(name);
          write(replacement, null, gen);
        });
      }
    }

    /**
     * Writes what a property has.
     *
     * @param known at the value of the property without the unknown values, or null when it has
     *     none
     */
    private static void write(Object value, @Nullable JsonParser known, JsonGenerator gen) {
      switch (value) {
        case UnrecognizedEnum unknown -> {
          if (known != null) {
            known.skipChildren();
          }
          writeValue(unknown, gen);
        }
        case List<?> unknown -> {
          gen.writeStartArray();
          if (known != null) {
            while (known.nextToken() != JsonToken.END_ARRAY) {
              gen.copyCurrentStructure(known);
            }
          }
          unknown.forEach(element -> writeValue((UnrecognizedEnum) element, gen));
          gen.writeEndArray();
        }
        case Map<?, ?> unknown -> {
          gen.writeStartObject();
          if (known != null) {
            while (known.nextToken() == JsonToken.PROPERTY_NAME) {
              String key = known.currentName();
              known.nextToken();
              if (!unknown.containsKey(key)) {
                gen.writeName(key);
                gen.copyCurrentStructure(known);
              }
            }
          }
          unknown.forEach((key, element) -> {
            gen.writeName((String) key);
            writeValue((UnrecognizedEnum) element, gen);
          });
          gen.writeEndObject();
        }
        case Unknowns.MemberJson member -> {
          if (known != null) {
            known.skipChildren();
          }
          gen.writePOJO(member.json());
        }
        default -> {
          if (known != null) {
            known.skipChildren();
          }
          gen.writeString((String) value);
        }
      }
    }

    private static void writeValue(UnrecognizedEnum unknown, JsonGenerator gen) {
      if (unknown.value() instanceof Integer number) {
        gen.writeNumber(number);
      } else {
        gen.writeString(unknown.value().toString());
      }
    }
  }

  /** Writes an inline member of a oneof into the object of its parent. */
  private static final class InlineSerializer extends ValueSerializer<Object> {

    private final ValueSerializer<Object> record;
    private final ValueSerializer<Object> unwrapping;

    InlineSerializer(ValueSerializer<Object> record, ValueSerializer<Object> unwrapping) {
      this.record = record;
      this.unwrapping = unwrapping;
    }

    @Override
    public boolean isUnwrappingSerializer() {
      return true;
    }

    @Override
    public void serialize(Object value, JsonGenerator gen, SerializationContext ctxt) {
      Map<String, Object> unknown = Unknowns.byJsonProperty((UnknownChecks<?>) value);
      if (unknown.isEmpty()) {
        unwrapping.serialize(value, gen, ctxt);
      } else {
        RecordSerializer.writeProperties(record, value, unknown, gen, ctxt);
      }
    }
  }
}
