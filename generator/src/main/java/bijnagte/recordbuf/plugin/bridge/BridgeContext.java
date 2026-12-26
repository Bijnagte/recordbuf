package bijnagte.recordbuf.plugin.bridge;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.InputTypes;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import org.jspecify.annotations.Nullable;

/**
 * Everything a {@link FormatBridge} needs for one generation run, fixed before the first file is
 * written: the plugin parameters, the type-resolution table of every file in the request (for
 * walking cross-file references), the formatter every rendered Java surface goes through, and the
 * request-wide input index of each schema format.
 *
 * @param params the parsed plugin parameters
 * @param table the request's type-resolution table
 * @param formatter the formatter the record, enum and bridge sources are passed through
 * @param graphqlInputs which messages get a GraphQL input type
 * @param jsonSchemaInputs which messages get a JSON Schema input definition
 */
public record BridgeContext(
    PluginParameters params,
    FileTable table,
    Formatter formatter,
    InputTypes graphqlInputs,
    InputTypes jsonSchemaInputs) {

  /**
   * A context with no request behind it: no parameters, an empty table, no formatting and no
   * inputs. Every {@link Feature} resolves to its default.
   */
  public static BridgeContext empty() {
    return parse(null);
  }

  /**
   * A context with no request behind it (see {@link #empty()}) over a protoc plugin-parameter
   * string; see {@link PluginParameters#parse}.
   */
  public static BridgeContext parse(@Nullable String parameter) {
    PluginParameters params = PluginParameters.parse(parameter);
    return new BridgeContext(
        params,
        new FileTable(params.effectivePackageSuffix(), params.flag(Feature.JACKSON)),
        Formatter.IDENTITY,
        InputTypes.none(),
        InputTypes.none());
  }

  /**
   * Whether {@code feature} is on for {@code file}; see {@link PluginParameters#enabled}.
   *
   * @throws IllegalStateException when the feature's parameter is not an on/off value
   */
  public boolean enabled(Feature feature, ProtoFile file) {
    return params.enabled(feature, file);
  }

  /** The run-wide {@code proto_mode}; see {@link PluginParameters#protoMode()}. */
  public PluginParameters.ProtoMode protoMode() {
    return params.protoMode();
  }

  /** The run-wide {@code avro_mode}; see {@link PluginParameters#avroMode()}. */
  public PluginParameters.AvroMode avroMode() {
    return params.avroMode();
  }

  /** The raw value of a plugin-parameter key, or {@code null} when the key is absent. */
  @Nullable
  public String raw(@Nullable String key) {
    return key == null ? null : params.raw(key);
  }
}
