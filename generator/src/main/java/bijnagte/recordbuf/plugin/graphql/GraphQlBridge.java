package bijnagte.recordbuf.plugin.graphql;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.plugin.bridge.BridgeContext;
import bijnagte.recordbuf.plugin.bridge.FormatBridge;
import bijnagte.recordbuf.plugin.bridge.PluginParameters;
import bijnagte.recordbuf.plugin.core.GeneratedFiles;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The GraphQL bridge: for an enabled file it emits a {@code .graphqls} schema of the file's types
 * and the generated wiring class that makes that schema executable over the file's records. Unlike
 * the Avro bridge it adds no conversion of the records: GraphQL serves them as they are.
 *
 * <p>Resolution is {@code per-file recordbuf.graphql option > graphql plugin flag > off}, via
 * {@link BridgeContext#enabled}; the default is off because the generated wiring references
 * graphql-java. GraphQL requires the Jackson surface: leaf rendering and {@code json_name}, dynamic
 * well-known types all come from it, so an enabled file with {@code recordbuf.jackson = false}
 * fails generation, and so does a run that asks for GraphQL with {@code jackson=off}. When the run
 * only turns Jackson off, a file's own {@code recordbuf.graphql} has no effect.
 *
 * <p>The schema is written to {@code graphql/<java package path>/<FileStem>.graphqls}, away from
 * the Java sources, so a build can package {@code **}{@code /*.graphqls} as classpath resources.
 * The wiring class {@code <FileStem>GraphQlWiring} sits in the file's Java package.
 *
 * <p>Two enabled files of one request can name the same outputs (the same file stem in the same
 * Java package, such as {@code a/pet.proto} and {@code b/pet.proto}). Keeping the first would
 * silently drop the other's schema and wiring, so generation fails instead. A bridge instance
 * serves one request, so it tracks the outputs it has emitted for that request only.
 */
public final class GraphQlBridge implements FormatBridge {

  /** The proto file that owns each output path emitted so far in this request. */
  private final Map<String, String> outputOwners = new HashMap<>();

  @Override
  public boolean enabledFor(ProtoFile file, BridgeContext ctx) {
    return ctx.enabled(Feature.GRAPHQL, file);
  }

  @Override
  public List<CodeGeneratorResponse.File> emit(ProtoFile file, BridgeContext ctx) {
    FileTable table = ctx.table();
    Formatter formatter = ctx.formatter();
    if (!file.jackson()) {
      if (ctx.params().jacksonOffByRun(file)) {
        throw new IllegalStateException(
            "GraphQL is enabled for "
                + file.fileName()
                + " by the graphql=on setting of the run, but the run also sets jackson=off; GraphQL"
                + " needs the Jackson surface, so drop one of the two settings, or set"
                + " recordbuf.jackson = true or recordbuf.graphql = false in the file");
      }
      throw new IllegalStateException(
          "GraphQL is enabled for "
              + file.fileName()
              + " (the recordbuf.graphql option or the graphql plugin flag) but the file has"
              + " recordbuf.jackson = false; GraphQL needs the Jackson surface, so remove"
              + " recordbuf.jackson = false or turn recordbuf.graphql off for this file");
    }
    if (file.messages().isEmpty() && file.enums().isEmpty()) {
      return List.of();
    }
    String schemaPath = GraphQlNames.schemaPath(file);
    String wiringPath = GraphQlNames.wiringPath(file);
    claim(schemaPath, file);
    claim(wiringPath, file);
    return List.of(
        GeneratedFiles.file(
            schemaPath,
            GraphQlSchemaGenerator.generate(file, table, plainTypes(ctx), ctx.graphqlInputs())),
        GeneratedFiles.file(
            wiringPath,
            GraphQlWiringSourceMapping.generate(
                file, table, plainTypes(ctx), ctx.graphqlInputs(), formatter)));
  }

  /**
   * The Java types the {@code graphql_plain_types} parameter keeps as {@code String} in the GraphQL
   * schema instead of a scalar, joined with {@code +} (a comma separates parameters): {@code
   * graphql_plain_types=java.time.LocalDate+java.math.BigDecimal}. Empty when absent.
   *
   * @throws IllegalStateException when a name is not a type that has a GraphQL scalar
   */
  // Empty segments are skipped below, so split()'s drop-trailing-empty behavior is intended.
  @SuppressWarnings("StringSplitter")
  static Set<String> plainTypes(BridgeContext ctx) {
    String value = ctx.raw(PluginParameters.GRAPHQL_PLAIN_TYPES);
    if (value == null || value.isBlank()) {
      return Set.of();
    }
    Set<String> types = new LinkedHashSet<>();
    for (String type : value.split("\\+")) {
      String name = type.trim();
      if (name.isEmpty()) {
        continue;
      }
      if (!GraphQlNames.SCALAR_JAVA_TYPES.contains(name)) {
        throw new IllegalStateException(
            "graphql_plain_types names \""
                + name
                + "\", which has no GraphQL scalar to opt out of; the types that do are "
                + new TreeSet<>(GraphQlNames.SCALAR_JAVA_TYPES));
      }
      types.add(name);
    }
    return Set.copyOf(types);
  }

  private void claim(String outputPath, ProtoFile file) {
    String earlier = outputOwners.putIfAbsent(outputPath, file.fileName());
    if (earlier != null) {
      throw new IllegalStateException(
          "GraphQL: "
              + earlier
              + " and "
              + file.fileName()
              + " both generate "
              + outputPath
              + " (the same file name in the same Java package); give one of them another file name"
              + " or java_package, or turn recordbuf.graphql off for one");
    }
  }
}
