package bijnagte.recordbuf.plugin.bridge;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.writer.GraphQlNames;
import bijnagte.recordbuf.plugin.writer.GraphQlSchemaGenerator;
import bijnagte.recordbuf.plugin.writer.GraphQlWiringSourceMapping;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The GraphQL bridge: for an enabled file it emits a {@code .graphqls} schema of the file's types
 * and the generated wiring class that makes that schema executable over the file's records. Unlike
 * the Avro bridge it adds no conversion of the records: GraphQL serves them as they are.
 *
 * <p>Resolution is {@code per-file recordbuf.graphql option > graphql plugin flag > off}, via
 * {@link BridgeContext#enabled}; the default is off because the generated wiring references
 * graphql-java. GraphQL requires the Jackson surface: leaf rendering, {@code json_name} and {@code
 * json_ignored} and dynamic well-known types all come from it, so an enabled file with {@code
 * recordbuf.jackson = false} fails generation.
 *
 * <p>The schema is written to {@code graphql/<java package path>/<FileStem>.graphqls}, away from
 * the Java sources, so a build can package {@code **}{@code /*.graphqls} as classpath resources.
 * The wiring class {@code <FileStem>GraphQlWiring} sits in the file's Java package.
 *
 * <p>Two enabled files of one request can name the same outputs (the same file stem in the same
 * Java package, such as {@code a/pet.proto} and {@code b/pet.proto}). Keeping the first would
 * silently drop the other's schema and wiring, so generation fails instead. The registry is built
 * per request, so the bridge instance tracks the outputs it has emitted for that request only.
 */
public final class GraphQlBridge implements FormatBridge {

  /** The proto file that owns each output path emitted so far in this request. */
  private final Map<String, String> outputOwners = new HashMap<>();

  private GraphQlBridge() {}

  @Override
  public boolean enabledFor(ProtoFile file, BridgeContext ctx) {
    return ctx.enabled(Feature.GRAPHQL, file);
  }

  @Override
  public List<? extends CodeGeneratorResponse.File> emit(
      ProtoFile file, BridgeContext ctx, FileTable table, Formatter formatter) {
    if (!enabledFor(file, ctx)) return List.of();
    if (!file.jackson()) {
      throw new IllegalStateException(
          "GraphQL is enabled for "
              + file.fileName()
              + " (the recordbuf.graphql option or the graphql plugin flag) but the file has"
              + " recordbuf.jackson = false; GraphQL needs the Jackson surface, so remove"
              + " recordbuf.jackson = false or turn recordbuf.graphql off for this file");
    }
    if (file.messages().isEmpty() && file.enums().isEmpty()) return List.of();
    String schemaPath = GraphQlNames.schemaPath(file);
    String wiringPath = GraphQlNames.wiringPath(file);
    claim(schemaPath, file);
    claim(wiringPath, file);
    return List.of(
        file(
            schemaPath,
            GraphQlSchemaGenerator.generate(
                file, table, ctx.graphqlPlainTypes(), ctx.graphqlInputs())),
        file(
            wiringPath,
            GraphQlWiringSourceMapping.generate(
                file, table, ctx.graphqlPlainTypes(), ctx.graphqlInputs(), formatter)));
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

  private static CodeGeneratorResponse.File file(String name, String content) {
    return CodeGeneratorResponse.File.newBuilder().setName(name).setContent(content).build();
  }

  /** The bridge the default registry ships. */
  public static GraphQlBridge instance() {
    return new GraphQlBridge();
  }
}
