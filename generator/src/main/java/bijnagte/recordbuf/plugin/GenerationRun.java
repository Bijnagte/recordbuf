package bijnagte.recordbuf.plugin;

import bijnagte.recordbuf.codegen.source.EnumSpec;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.InterfaceSpec;
import bijnagte.recordbuf.codegen.source.Type;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.avro.AvroBridge;
import bijnagte.recordbuf.plugin.bridge.BridgeContext;
import bijnagte.recordbuf.plugin.bridge.BridgeRegistry;
import bijnagte.recordbuf.plugin.bridge.PluginParameters;
import bijnagte.recordbuf.plugin.core.EnumSourceMapping;
import bijnagte.recordbuf.plugin.core.GeneratedFiles;
import bijnagte.recordbuf.plugin.core.RecordSourceMapping;
import bijnagte.recordbuf.plugin.core.ViewSourceMapping;
import bijnagte.recordbuf.plugin.graphql.GraphQlBridge;
import bijnagte.recordbuf.plugin.grpc.GrpcBridge;
import bijnagte.recordbuf.plugin.jsonschema.JsonSchemaBridge;
import bijnagte.recordbuf.plugin.model.Enum;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.IdentityCases;
import bijnagte.recordbuf.plugin.model.InlineOneofs;
import bijnagte.recordbuf.plugin.model.InputTypes;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.JavaTypeNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.ModelLoader;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.model.SealedMessages;
import bijnagte.recordbuf.plugin.model.SupportedSyntax;
import bijnagte.recordbuf.plugin.model.ViewNaming;
import bijnagte.recordbuf.plugin.model.Views;
import bijnagte.recordbuf.plugin.nativeimage.NativeImageEmitter;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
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
  private final PluginParameters.ProtoMode protoMode;
  private final PluginParameters.AvroMode avroMode;
  private final FileTable table;
  private final Map<String, ProtoFile> models;
  private final BridgeContext bridgeContext;
  private final BridgeRegistry bridgeRegistry;
  private final NativeImageEmitter nativeImageEmitter = new NativeImageEmitter();
  private final List<String> filesToGenerate;

  /** Java packages whose {@code package-info.java} is already in the output. */
  private final Set<String> emittedPackageInfos = new LinkedHashSet<>();

  GenerationRun(CodeGeneratorRequest request, PluginParameters params, Formatter formatter) {
    this.formatter = formatter;
    // Resolving the modes here validates their values before any file is written.
    this.protoMode = params.protoMode();
    this.avroMode = params.avroMode();
    this.table = new FileTable(params.effectivePackageSuffix(), params.flag(Feature.JACKSON));
    // An explicit empty package_suffix in native/both is only safe when every generated file
    // nests its protobuf-java classes under an outer class (java_multiple_files unset): with
    // java_multiple_files the record and the reference share one top-level class name in one
    // package, which does not compile. Fail loudly instead of emitting it.
    if (protoMode != PluginParameters.ProtoMode.DIRECT
        && params.effectivePackageSuffix().isEmpty()) {
      for (FileDescriptorProto fdp : request.getProtoFileList()) {
        if (!request.getFileToGenerateList().contains(fdp.getName())) {
          continue;
        }
        if (fdp.getOptions().getJavaMultipleFiles()) {
          throw new IllegalStateException(
              "package_suffix is empty but proto_mode is "
                  + protoMode.name().toLowerCase(Locale.ROOT)
                  + " and file \""
                  + fdp.getName()
                  + "\" sets java_multiple_files, so the record and the protobuf-java class would"
                  + " share one top-level name in one package; set package_suffix to a non-empty"
                  + " value (for example .rec) or drop java_multiple_files");
        }
      }
    }
    table.addAll(request.getProtoFileList());
    // recordbuf's options file configures the plugin and is not a model: its option messages must
    // not become records when a build compiles it alongside its own protos.
    this.filesToGenerate =
        request.getFileToGenerateList().stream()
            .filter(f -> !CodeGenerator.OPTIONS_FILE.equals(f))
            .toList();

    // Identity subtypes, views and input types are indexed over every generated file
    // before any file is written, because their closures cross files. Each file is loaded once;
    // the inputs of each format are indexed from the plain models, and generation uses the models
    // with
    // the identity decisions, then the view facts, applied. The views are indexed from the
    // identity-applied models, so the view model a flattened field holds carries its identity
    // decisions too.
    Map<String, ProtoFile> plainModels = new LinkedHashMap<>();
    for (String fileName : filesToGenerate) {
      FileDescriptorProto fdp = requireFile(fileName);
      SupportedSyntax.require(fdp);
      ProtoFile plain = new ModelLoader(table, table.javaPackage(fdp)).load(fdp);
      if (protoMode != PluginParameters.ProtoMode.DIRECT) {
        // In native/both every message gets an Interop converter. A singular java_type (format)
        // field must be `optional` there: a bare proto3 string's reference getter returns "" for
        // both absent and explicitly empty, so the converter cannot map absent to null without
        // swallowing an explicit empty string, which a format field must fail loud on. A repeated
        // format field needs no `optional`: the reference's repeated getter is always present.
        for (Message message : plain.messages()) {
          requireOptionalFormatFields(fileName, message);
        }
      }
      plainModels.put(fileName, plain);
    }
    JavaTypeNames.requireUsable(plainModels.values());
    IdentityCases identityCases = IdentityCases.of(table, plainModels);
    Map<String, ProtoFile> identityModels = new LinkedHashMap<>();
    plainModels.forEach(
        (fileName, plain) -> identityModels.put(fileName, identityCases.apply(plain)));
    Views views =
        Views.of(table, identityModels, new ViewNaming(params.viewPrefix(), params.viewSuffix()));
    this.models = new LinkedHashMap<>();
    identityModels.forEach((fileName, file) -> models.put(fileName, views.apply(file)));
    models.putAll(SealedMessages.apply(table, views, models));
    // Under the Serde shape these oneofs have no JSON, so nothing in it can clash.
    if (!params.flag(Feature.MICRONAUT_SERDE)) {
      InlineOneofs.check(plainModels.values().stream().filter(ProtoFile::jackson).toList(), table);
    }
    table.setGenerated(models);
    InputTypes graphqlInputs =
        InputTypes.of(
            table,
            plainModels,
            InputTypes.Format.GRAPHQL,
            file -> params.enabled(Feature.GRAPHQL, file) && file.jackson());
    InputTypes jsonSchemaInputs =
        InputTypes.of(
            table,
            plainModels,
            InputTypes.Format.JSON_SCHEMA,
            file -> params.enabled(Feature.JSON_SCHEMA, file) && file.jackson());
    this.bridgeContext =
        new BridgeContext(params, table, formatter, graphqlInputs, jsonSchemaInputs);
    // Bridges keep per-run state (output-path ownership), so each run gets its own.
    this.bridgeRegistry =
        new BridgeRegistry(
            List.of(
                new AvroBridge(), new GraphQlBridge(), new JsonSchemaBridge(), new GrpcBridge()));
  }

  /** The run-wide {@code proto_mode}; see {@link PluginParameters#protoMode()}. */
  PluginParameters.ProtoMode protoMode() {
    return protoMode;
  }

  /** The run-wide {@code avro_mode}; see {@link PluginParameters#avroMode()}. */
  PluginParameters.AvroMode avroMode() {
    return avroMode;
  }

  CodeGeneratorResponse generate() {
    List<CodeGeneratorResponse.File> outFiles = new ArrayList<>();
    bridgeRegistry.prepareAll(
        filesToGenerate.stream()
            .map(fileName -> Objects.requireNonNull(models.get(fileName)))
            .toList(),
        bridgeContext);
    for (String fileName : filesToGenerate) {
      outFiles.addAll(generateForFile(fileName));
    }

    CodeGeneratorResponse.Builder resp = CodeGeneratorResponse.newBuilder();
    resp.setSupportedFeatures(
        CodeGeneratorResponse.Feature.FEATURE_PROTO3_OPTIONAL_VALUE
            | CodeGeneratorResponse.Feature.FEATURE_SUPPORTS_EDITIONS_VALUE);
    resp.setMinimumEdition(SupportedSyntax.MINIMUM.getNumber());
    resp.setMaximumEdition(SupportedSyntax.MAXIMUM.getNumber());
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
    if (fdp == null) {
      throw new IllegalStateException("file not found: " + fileName);
    }
    return fdp;
  }

  private List<CodeGeneratorResponse.File> generateForFile(String fileName) {
    FileDescriptorProto fdp = requireFile(fileName);

    String javaPkg = table.javaPackage(fdp);
    ProtoFile pf = Objects.requireNonNull(models.get(fileName), fileName);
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
          generateEnum(
              javaPkg,
              GeneratedFiles.javaPath(javaPkg, JavaNames.cap(e.name())),
              e,
              fileName,
              pf.jackson(),
              bridgeContext.enabled(Feature.MICRONAUT_SERDE, pf)));
    }
    for (var m : pf.messages()) {
      files.addAll(
          generateRecord(
              javaPkg,
              m,
              pf,
              bridgeContext.enabled(Feature.MICRONAUT_SERDE, pf),
              table.javaPackageWithoutSuffix(fdp),
              table.protobufJavaHost(fdp, m.name())));
      // A top-level view's interface is a top-level type of its own; a nested one is nested in
      // the enclosing record.
      if (m.viewInterface() != null) {
        files.add(generateViewInterface(javaPkg, m, pf));
      }
    }
    files.addAll(bridgeRegistry.emitAll(pf, bridgeContext));
    if (bridgeContext.enabled(Feature.NATIVE_IMAGE, pf)) {
      files.addAll(nativeImageEmitter.emit(pf, bridgeRegistry.nativeImageHints(pf, bridgeContext)));
    }
    return files;
  }

  /**
   * Maps the {@link Enum} model through {@link EnumSourceMapping} to an {@link EnumSpec} and
   * renders it under the generated-by header.
   */
  private CodeGeneratorResponse.File generateEnum(
      String javaPkg,
      String outName,
      Enum e,
      String sourceName,
      boolean jackson,
      boolean micronautSerde) {
    EnumSpec ast = EnumSourceMapping.toSource(e, javaPkg, jackson, micronautSerde);
    String source = GeneratedFiles.javaSource(sourceName, javaPkg, ast, formatter);
    return GeneratedFiles.file(outName, source);
  }

  /**
   * Maps the {@link Message} model through {@link RecordSourceMapping#toSourceForMode} for the
   * run's proto mode and renders it under the generated-by header. A sealed message gives a file
   * for its interface and one for each record.
   */
  private List<CodeGeneratorResponse.File> generateRecord(
      String javaPkg,
      Message m,
      ProtoFile file,
      boolean micronautSerde,
      String refPkg,
      @Nullable String refHost) {
    List<Type> types =
        RecordSourceMapping.toSourceForMode(
            m, file.fileName(), file.jackson(), micronautSerde, protoMode, refPkg, refHost);
    // In native and both modes a message has a protobuf-java adapter, so its own type is
    // registered as external and the protobuf-java class of the same short name is written fully
    // qualified.
    Set<TypeRef> externalRefs =
        protoMode == PluginParameters.ProtoMode.DIRECT ? Set.of() : Set.of(m.type());
    // The records of a sealed message inherit the member types of its interface, whose names then
    // mean those types in their files.
    List<TypeRef> inherited = types.getFirst().nested().stream().map(Type::name).toList();
    List<CodeGeneratorResponse.File> files = new ArrayList<>();
    for (Type type : types) {
      boolean isVariant = !files.isEmpty();
      String source =
          GeneratedFiles.javaSource(
              file,
              javaPkg,
              type,
              isVariant ? Set.of() : externalRefs,
              isVariant ? inherited : List.of(),
              formatter);
      String name = ((TypeRef.Named) type.name()).shortName();
      files.add(GeneratedFiles.file(GeneratedFiles.javaPath(javaPkg, name), source));
    }
    return files;
  }

  /** Renders the view interface of the top-level view {@code m} as its own file. */
  private CodeGeneratorResponse.File generateViewInterface(
      String javaPkg, Message m, ProtoFile file) {
    InterfaceSpec ast = ViewSourceMapping.viewInterface(m);
    String source = GeneratedFiles.javaSource(file, javaPkg, ast, Set.of(), formatter);
    return GeneratedFiles.file(GeneratedFiles.javaPath(javaPkg, ast.name().shortName()), source);
  }

  /**
   * Emits the per-package {@code package-info.java} marking every type in the generated package
   * {@code @NullMarked}, so a consumer's NullAway ({@code OnlyNullMarked=true}) analyses the
   * generated records and not the protobuf-java reference output. Built as a raw string because the
   * annotation precedes the package element.
   */
  private CodeGeneratorResponse.File emitPackageInfo(String javaPkg) {
    String name = GeneratedFiles.javaPath(javaPkg, "package-info");
    // Formatted like every other rendered surface, so the output is formatter-canonical.
    String content =
        formatter.format(
            """
            /*
             * %s
             */
            @NullMarked
            package %s;

            import org.jspecify.annotations.NullMarked;
            """
                .formatted(GeneratedFiles.MARKER, javaPkg));
    return GeneratedFiles.file(name, content);
  }

  /**
   * Fails when a singular {@code java_type} field in {@code message} (or a nested message) is not
   * {@code optional}.
   */
  private static void requireOptionalFormatFields(String fileName, Message message) {
    for (Field f : message.fields()) {
      if (f.shape() instanceof FieldShape.Scalar scalar
          && scalar.formatJavaType() != null
          && f.label() != FieldLabel.REPEATED
          && !f.facts().presence()) {
        throw new IllegalStateException(
            "recordbuf.java_type is set on field \""
                + f.name()
                + "\" of message \""
                + message.name()
                + "\" in file \""
                + fileName
                + "\" but the run's proto_mode generates an Interop converter for it: a format"
                + " field there must be declared `optional`, so the reference can tell absent from"
                + " an explicitly empty string");
      }
    }
    for (Message nested : message.nestedMessages()) {
      requireOptionalFormatFields(fileName, nested);
    }
  }
}
