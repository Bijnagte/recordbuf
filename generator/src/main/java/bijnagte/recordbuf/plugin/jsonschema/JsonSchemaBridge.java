package bijnagte.recordbuf.plugin.jsonschema;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.plugin.bridge.BridgeContext;
import bijnagte.recordbuf.plugin.bridge.FormatBridge;
import bijnagte.recordbuf.plugin.bridge.PluginParameters;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The JSON Schema bridge: for an enabled file it emits one JSON Schema document describing the JSON
 * the file's records read and write through the Jackson surface. It adds no Java: the schema is the
 * whole deliverable, for clients that generate from it or validate against it.
 *
 * <p>Resolution is {@code per-file recordbuf.json_schema option > jsonschema plugin flag > off},
 * via {@link BridgeContext#enabled}. The spec version comes from the {@code jsonschema_version}
 * parameter, defaulting to the newest supported one. The schema describes the Jackson JSON, so an
 * enabled file with {@code recordbuf.jackson = false} fails generation.
 *
 * <p>The schema is written to {@code jsonschema/<java package path>/<FileStem>.schema.json}, away
 * from the Java sources, so a build can package {@code **}{@code /*.schema.json} as classpath
 * resources. Two enabled files of one request can name the same output (the same file stem in the
 * same Java package); generation fails rather than silently dropping one. The registry is built per
 * request, so the bridge tracks the outputs it has emitted for that request only.
 */
public final class JsonSchemaBridge implements FormatBridge {

  /** The proto file that owns each output path emitted so far in this request. */
  private final Map<String, String> outputOwners = new HashMap<>();

  private JsonSchemaBridge() {}

  @Override
  public boolean enabledFor(ProtoFile file, BridgeContext ctx) {
    return ctx.enabled(Feature.JSON_SCHEMA, file);
  }

  @Override
  public List<? extends CodeGeneratorResponse.File> emit(
      ProtoFile file, BridgeContext ctx, FileTable table, Formatter formatter) {
    if (!enabledFor(file, ctx)) return List.of();
    if (!file.jackson()) {
      throw new IllegalStateException(
          "JSON Schema is enabled for "
              + file.fileName()
              + " (the recordbuf.json_schema option or the jsonschema plugin flag) but the file has"
              + " recordbuf.jackson = false; the schema describes the Jackson JSON, so remove"
              + " recordbuf.jackson = false or turn recordbuf.json_schema off for this file");
    }
    JsonSchemaVersion version = schemaVersion(ctx);
    if (file.messages().isEmpty() && file.enums().isEmpty()) return List.of();
    String path = JsonSchemaNames.schemaPath(file);
    String earlier = outputOwners.putIfAbsent(path, file.fileName());
    if (earlier != null) {
      throw new IllegalStateException(
          "JSON Schema: "
              + earlier
              + " and "
              + file.fileName()
              + " both generate "
              + path
              + " (the same file name in the same Java package); give one of them another file name"
              + " or java_package, or turn recordbuf.json_schema off for one");
    }
    String content =
        JsonSchemaGenerator.generate(file, table, version, other -> emitsSchema(other, ctx));
    return List.of(
        CodeGeneratorResponse.File.newBuilder().setName(path).setContent(content).build());
  }

  /** Whether {@code file} gets a schema of its own, so a reference into it can resolve. */
  private static boolean emitsSchema(ProtoFile file, BridgeContext ctx) {
    return ctx.enabled(Feature.JSON_SCHEMA, file)
        && file.jackson()
        && !(file.messages().isEmpty() && file.enums().isEmpty());
  }

  /**
   * The JSON Schema spec version the {@code jsonschema_version} parameter selects: absent, blank or
   * {@code latest} resolves to the newest supported version.
   *
   * @throws IllegalStateException when the value names no supported version
   */
  static JsonSchemaVersion schemaVersion(BridgeContext ctx) {
    return JsonSchemaVersion.parse(ctx.raw(PluginParameters.JSON_SCHEMA_VERSION));
  }

  /** The bridge the generator registers by default. */
  public static JsonSchemaBridge instance() {
    return new JsonSchemaBridge();
  }
}
