package bijnagte.recordbuf.plugin;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.TypeCollector;
import bijnagte.recordbuf.codegen.source.EnumSpec;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.avro.AvroBridge;
import bijnagte.recordbuf.plugin.bridge.BridgeContext;
import bijnagte.recordbuf.plugin.bridge.BridgeRegistry;
import bijnagte.recordbuf.plugin.bridge.PluginParameters;
import bijnagte.recordbuf.plugin.core.EnumSourceMapping;
import bijnagte.recordbuf.plugin.core.RecordSourceMapping;
import bijnagte.recordbuf.plugin.graphql.GraphQlBridge;
import bijnagte.recordbuf.plugin.grpc.GrpcBridge;
import bijnagte.recordbuf.plugin.jsonschema.JsonSchemaBridge;
import bijnagte.recordbuf.plugin.model.Enum;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.GraphQlInputs;
import bijnagte.recordbuf.plugin.model.IdentityCases;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.ModelLoader;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One code-generation request. Construction indexes the request's files (type table, identity
 * subtypes, GraphQL inputs) and creates fresh bridges; {@link #generate} then writes every file in
 * {@code file_to_generate}. The only mutable state is the set of package-infos already emitted.
 */
final class GenerationRun {

  private static final Logger LOG = LoggerFactory.getLogger(GenerationRun.class);

  private final Formatter formatter;
  private final FileTable table;
  private final Map<String, ProtoFile> models;
  private final BridgeContext bridgeContext;
  private final BridgeRegistry bridgeRegistry;
  private final List<String> filesToGenerate;

  /** Java packages whose {@code package-info.java} is already in the output. */
  private final Set<String> emittedPackageInfos = new LinkedHashSet<>();

  GenerationRun(CodeGeneratorRequest request, PluginParameters params, Formatter formatter) {
    this.formatter = formatter;
    this.table = new FileTable(params.packageSuffix());
    table.addAll(request.getProtoFileList());
    // recordbuf's options file configures the plugin and is not a model: its option messages must
    // not become records when a build compiles it alongside its own protos.
    this.filesToGenerate =
        request.getFileToGenerateList().stream()
            .filter(f -> !CodeGenerator.OPTIONS_FILE.equals(f))
            .toList();

    // Identity subtypes and GraphQL input types are indexed over every generated file before any
    // file is written, because their closures cross files. Each file is loaded once; the GraphQL
    // inputs are indexed from the plain models, and generation uses the models with the identity
    // decisions applied.
    Map<String, ProtoFile> plainModels = new LinkedHashMap<>();
    for (String fileName : filesToGenerate) {
      FileDescriptorProto fdp = requireFile(fileName);
      plainModels.put(fileName, new ModelLoader(table, table.javaPackage(fdp)).load(fdp));
    }
    IdentityCases identityCases = IdentityCases.of(table, plainModels);
    this.models = new LinkedHashMap<>();
    plainModels.forEach((fileName, plain) -> models.put(fileName, identityCases.apply(plain)));
    GraphQlInputs graphqlInputs =
        GraphQlInputs.of(table, plainModels, file -> params.enabled(Feature.GRAPHQL, file));
    this.bridgeContext = new BridgeContext(params, table, formatter, graphqlInputs);
    // Bridges keep per-run state (output-path ownership), so each run gets its own.
    this.bridgeRegistry =
        new BridgeRegistry(
            List.of(
                new AvroBridge(), new GraphQlBridge(), new JsonSchemaBridge(), new GrpcBridge()));
  }

  CodeGeneratorResponse generate() {
    List<CodeGeneratorResponse.File> outFiles = new ArrayList<>();
    for (String fileName : filesToGenerate) {
      outFiles.addAll(generateForFile(fileName));
    }

    CodeGeneratorResponse.Builder resp = CodeGeneratorResponse.newBuilder();
    resp.setSupportedFeatures(CodeGeneratorResponse.Feature.FEATURE_PROTO3_OPTIONAL_VALUE);
    // A file's bridged messages can share a package and compile to the same class names (each
    // message's own specific class and the shared unknown-field entry record), so the same output
    // file can be emitted more than once. protoc rejects duplicate file names; the duplicates are
    // identical, so keeping the first is lossless.
    var seenFileNames = new LinkedHashSet<String>();
    for (CodeGeneratorResponse.File f : outFiles) {
      if (seenFileNames.add(f.getName())) {
        resp.addFile(f);
      }
    }
    return resp.build();
  }

  private FileDescriptorProto requireFile(String fileName) {
    FileDescriptorProto fdp = table.byName(fileName);
    if (fdp == null) throw new IllegalStateException("file not found: " + fileName);
    return fdp;
  }

  private List<CodeGeneratorResponse.File> generateForFile(String fileName) {
    FileDescriptorProto fdp = requireFile(fileName);

    String javaPkg = table.javaPackage(fdp);
    ProtoFile pf = Objects.requireNonNull(models.get(fileName), fileName);
    String outDir = javaPkg.replace('.', '/') + "/";
    LOG.debug(
        "generating {} -> package {} ({} message(s), {} enum(s))",
        fdp.getName(),
        javaPkg,
        pf.messages().size(),
        pf.enums().size());
    List<CodeGeneratorResponse.File> files = new ArrayList<>();

    // A package-info is per Java package, not per proto file: emit it once, ahead of the
    // package's type files. Only a file that generates a type claims the package (a type-less file
    // such as the options proto would leave an empty @NullMarked package), and the bare root
    // package has no declaration to mark.
    boolean generatesType = !pf.messages().isEmpty() || !pf.enums().isEmpty();
    if (generatesType && !javaPkg.isEmpty() && emittedPackageInfos.add(javaPkg)) {
      files.add(emitPackageInfo(javaPkg));
    }

    // One file per top-level type: Java requires the public type name to match the file name.
    for (var e : pf.enums()) {
      files.add(
          generateEnum(fdp, javaPkg, outDir + JavaNames.cap(e.name()) + ".java", e, pf.jackson()));
    }
    for (var m : pf.messages()) {
      files.add(
          generateRecord(
              fdp, javaPkg, outDir + JavaNames.cap(m.name()) + ".java", m, pf.jackson()));
    }
    files.addAll(bridgeRegistry.emitAll(pf, bridgeContext));
    return files;
  }

  /**
   * Maps the {@link Enum} model through {@link EnumSourceMapping} to an {@link EnumSpec}, wraps it
   * in a {@link JavaFile} under the generated-by header and renders it.
   */
  private CodeGeneratorResponse.File generateEnum(
      FileDescriptorProto fdp, String javaPkg, String outName, Enum e, boolean jackson) {
    TypeCollector ci = new TypeCollector(javaPkg);
    Javadoc header =
        Javadoc.builder()
            .text("Generated by recordbuf -- DO NOT EDIT.\nProto: ", fdp.getName())
            .build();
    EnumSpec ast = EnumSourceMapping.toSource(e, javaPkg, jackson);
    JavaFile javaFile = new JavaFile(javaPkg, header, ast, ci);
    String source = SourceRenderer.render(javaFile, formatter);
    return CodeGeneratorResponse.File.newBuilder().setName(outName).setContent(source).build();
  }

  /**
   * Maps the {@link Message} model through {@link RecordSourceMapping#toSourceWithCodec} to a
   * {@link RecordSpec} with a nested {@code Codec}, wraps it in a {@link JavaFile} under the
   * generated-by header and renders it.
   */
  private CodeGeneratorResponse.File generateRecord(
      FileDescriptorProto fdp, String javaPkg, String outName, Message m, boolean jackson) {
    Javadoc header =
        Javadoc.builder()
            .text("Generated by recordbuf -- DO NOT EDIT.\nProto: ", fdp.getName())
            .build();
    RecordSpec ast = RecordSourceMapping.toSourceWithCodec(m, jackson);
    // A message with protobuf-java interop registers its own type as external, so the protobuf-java
    // class of the same short name is written fully qualified.
    Set<TypeRef> externalRefs = m.protobufJava() != null ? Set.of(m.type()) : Set.of();
    JavaFile javaFile =
        new JavaFile(javaPkg, header, ast, new TypeCollector(javaPkg), externalRefs);
    String source = SourceRenderer.render(javaFile, formatter);
    return CodeGeneratorResponse.File.newBuilder().setName(outName).setContent(source).build();
  }

  /**
   * Emits the per-package {@code package-info.java} marking every type in the generated package
   * {@code @NullMarked}, so a consumer's NullAway ({@code OnlyNullMarked=true}) analyses the
   * generated records and not the protobuf-java reference output. Built as a raw string because the
   * annotation precedes the package element.
   */
  private CodeGeneratorResponse.File emitPackageInfo(String javaPkg) {
    String name = javaPkg.replace('.', '/') + "/package-info.java";
    // Formatted like every other rendered surface, so the output is formatter-canonical.
    String content =
        formatter.format(
            """
            /*
             * Generated by recordbuf -- DO NOT EDIT.
             */
            @NullMarked
            package %s;

            import org.jspecify.annotations.NullMarked;
            """
                .formatted(javaPkg));
    return CodeGeneratorResponse.File.newBuilder().setName(name).setContent(content).build();
  }
}
