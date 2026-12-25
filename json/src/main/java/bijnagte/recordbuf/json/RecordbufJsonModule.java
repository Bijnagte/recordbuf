package bijnagte.recordbuf.json;

import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.FieldMask;
import bijnagte.recordbuf.runtime.Unknown;
import java.util.Objects;
import java.util.function.Consumer;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.module.SimpleModule;

/**
 * The recordbuf Jackson module: registers recordbuf's JSON mappings for the runtime value types —
 * {@link Bytes} as a base64 string ({@link JsonBytes}), {@link FieldMask} as an array of its
 * lowerCamel paths ({@link JsonFieldMask}), and {@link Empty} as {@code {}} ({@link JsonEmpty}).
 *
 * <p>It is listed in {@code META-INF/services/tools.jackson.databind.JacksonModule}, so Jackson 3's
 * opt-in service discovery ({@code JsonMapper.builder().findAndAddModules()}) picks it up; it can
 * also be registered directly with {@code addModule(new RecordbufJsonModule())}. A bare {@code new
 * JsonMapper()} does not run discovery (verified against 3.1.8), which is why generated records pin
 * each pair per field: they keep the contract under any mapper, and the module covers hand-written
 * types holding these values.
 */
public final class RecordbufJsonModule extends SimpleModule {

  private static final long serialVersionUID = 1L;

  /** Creates the module (the public no-arg constructor service discovery requires). */
  public RecordbufJsonModule() {
    super("RecordbufJsonModule");
    addSerializer(Bytes.class, new JsonBytes.B64Serializer());
    addDeserializer(Bytes.class, new JsonBytes.B64Deserializer());
    addSerializer(FieldMask.class, new JsonFieldMask.Serializer());
    addDeserializer(FieldMask.class, new JsonFieldMask.Deserializer());
    addSerializer(Empty.class, new JsonEmpty.Serializer());
    addDeserializer(Empty.class, new JsonEmpty.Deserializer());
  }

  /**
   * A module for an app that passes messages on and may have an older schema than the ones it talks
   * to. A mapper with it reads what would otherwise fail: an enum value or a oneof member that the
   * schema does not have. The field has the default and the oneof is not set, and the record keeps
   * the value and writes it back. Any mapper keeps unknown properties.
   *
   * <pre>{@code
   * JsonMapper.builder()
   *     .addModule(RecordbufJsonModule.keepUnknowns(u -> log.warn("{}: {}", u.path(), u.message())))
   *     .build();
   * }</pre>
   *
   * <p>Use the same mapper to write: one without the module writes the default. A record that holds
   * a name cannot be written to the protobuf wire or to Avro, because its number is not known; see
   * {@link bijnagte.recordbuf.runtime.UnknownChecks#withoutUnrecognizedNames()}.
   *
   * @param handler called with each such value when it is read, with its path in the document. What
   *     it throws fails the read
   * @return the module, to add beside this one
   */
  public static JacksonModule keepUnknowns(Consumer<Unknown> handler) {
    return new KeepUnknowns(Objects.requireNonNull(handler, "handler"));
  }
}
