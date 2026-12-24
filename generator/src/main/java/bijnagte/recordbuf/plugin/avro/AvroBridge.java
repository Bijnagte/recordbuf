package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.bridge.BridgeContext;
import bijnagte.recordbuf.plugin.bridge.FormatBridge;
import bijnagte.recordbuf.plugin.bridge.NativeImageHints;
import bijnagte.recordbuf.plugin.bridge.PluginParameters;
import bijnagte.recordbuf.plugin.core.GeneratedFiles;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.apache.avro.Schema;
import org.apache.avro.compiler.specific.SpecificCompiler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The Avro wire-format bridge: the {@link FormatBridge} that, for an enabled file, adds an Avro
 * view of every message and enum, in one of two modes. Protobuf remains the only wire format: a
 * message's {@code Codec} is never touched; the bridge only adds the Avro surface.
 *
 * <p>In the default <em>wrapper</em> mode each message gets a {@code <Name>Avro} wrapper, a
 * specific record that holds the recordbuf record and writes and reads it directly on Avro's
 * encoder and decoder (see {@code WrapperSourceMapping}), and each other named record (the
 * unknown-field entry, the oneof value record, the dynamic well-known-type envelope, map pair
 * entries) gets a small carrier class. With {@code avro_mode=native} (a run-wide parameter with no
 * file option, because a wrapper and a native class would claim the same name) the bridge instead
 * runs {@code org.apache.avro.compiler.specific.SpecificCompiler} in-process over the schema and
 * emits Avro's own specific classes beside a generated {@code <Name>AvroConverter} that converts
 * the record to and from them.
 *
 * <p>Both modes emit the same schema: a per-file {@code .avsc} covering the <em>whole reachable
 * type graph</em> (the root record plus every cross-file reference it reaches, resolved through the
 * request's {@link FileTable}) as one Avro package with the trailing unknown-field carrier, so a
 * single {@code protoc --recordbuf_out} invocation is enough. The Avro namespace is the proto
 * package, and the wrappers, carriers and native classes are generated into it, apart from the
 * record package (the proto's Java package with the {@code package_suffix}, {@code .rec} by
 * default), which holds the records and, in native mode, the converters.
 *
 * <p>Enablement is {@code per-file recordbuf.avro option > avro plugin parameter > on}, via {@link
 * BridgeContext#enabled}.
 */
public final class AvroBridge implements FormatBridge {

  /** The binary names of the record twins emitted for each proto file of this request so far. */
  private final Map<String, SortedSet<String>> twinsByFile = new HashMap<>();

  /**
   * Every named type a document of this request has defined, by Avro full name. A class is emitted
   * once per request, so a second document must define the name the same way.
   */
  private final Map<String, Definition> definitionsByFullName = new HashMap<>();

  /**
   * The request-wide named branches of each namespace's shared {@code RecordbufOneofValue} union,
   * so every document of the namespace defines it the same way.
   */
  private final OneofValueUnions oneofValueUnions = new OneofValueUnions();

  /** The files whose documents have contributed to {@link #oneofValueUnions}. */
  private final Set<String> plannedFiles = new HashSet<>();

  /** Generates the specific classes of one {@code .avsc} document. */
  private final SpecificGenerator specificGenerator;

  /** Where a named type was first defined in this request, and how. */
  private record Definition(String fileName, String canonicalJson) {}

  /** The seam for the specific-class generation step. */
  @FunctionalInterface
  interface SpecificGenerator {
    /** Generate the specific classes of the document, as {@link SpecificFile}s. */
    List<SpecificFile> generate(String avscJson) throws IOException;
  }

  /** An Avro bridge whose specific classes come from Avro's own {@code SpecificCompiler}. */
  public AvroBridge() {
    this(AvroBridge::generateSpecifics);
  }

  /** An Avro bridge with its own specific-class generation step, for tests. */
  AvroBridge(SpecificGenerator specificGenerator) {
    this.specificGenerator = specificGenerator;
  }

  @Override
  public boolean enabledFor(ProtoFile file, BridgeContext ctx) {
    return ctx.enabled(Feature.AVRO, file);
  }

  @Override
  public void prepare(List<ProtoFile> files, BridgeContext ctx) {
    for (ProtoFile file : files) {
      planOneofValues(file, ctx);
    }
  }

  /**
   * Adds the shared oneof-value branches the documents of {@code file} need to {@link
   * #oneofValueUnions}, walking the roots as {@link #emit} does. A graph with no Avro mapping
   * contributes nothing: {@link #emit} reports it.
   */
  private void planOneofValues(ProtoFile file, BridgeContext ctx) {
    if (file.messages().isEmpty() || !plannedFiles.add(file.fileName())) {
      return;
    }
    boolean logicalTypes = ctx.enabled(Feature.AVRO_LOGICAL_TYPES, file);
    Set<String> seenFqns = new HashSet<>();
    for (Message root : file.messages()) {
      AvroRegistry registry;
      try {
        registry = AvroRegistry.build(file, root, ctx.table(), logicalTypes);
      } catch (AvroUnsupportedException unmapped) {
        return;
      }
      boolean alreadyEmitted = seenFqns.contains(registry.fqnOf(root));
      seenFqns.addAll(registry.protoFqns());
      if (!alreadyEmitted) {
        registry.contributeTo(oneofValueUnions);
      }
    }
  }

  @Override
  public List<CodeGeneratorResponse.File> emit(ProtoFile file, BridgeContext ctx) {
    planOneofValues(file, ctx);
    FileTable table = ctx.table();
    Formatter formatter = ctx.formatter();
    if (file.messages().isEmpty()) {
      return List.of(); // no top-level message: nothing to bridge
    }
    // Each top-level message is a root unless an earlier root already reaches it. A message in an
    // earlier root's graph is emitted with that root, not again. The shared records (unknown-field
    // entry, oneof value) repeat in every root's document, and define the same way in each, so the
    // response keeps the first copy of each file.
    List<CodeGeneratorResponse.File> all = new ArrayList<>();
    SortedSet<String> twins = new TreeSet<>();
    twinsByFile.put(file.fileName(), twins);
    Set<String> seenFqns = new HashSet<>();
    for (Message root : file.messages()) {
      Set<String> rootFqns = new HashSet<>();
      emitRoot(
          file,
          root,
          table,
          formatter,
          all,
          twins,
          rootFqns,
          seenFqns,
          ctx.enabled(Feature.AVRO_LOGICAL_TYPES, file),
          ctx.avroMode() == PluginParameters.AvroMode.NATIVE);
      seenFqns.addAll(rootFqns);
    }
    return List.copyOf(all);
  }

  /**
   * Emit the Avro surface of one root message: its reachable graph's schemas, then, in native mode,
   * the specific records and converters or, in wrapper mode, a wrapper per message and a carrier
   * per other named record. A root an earlier one already reached emits nothing.
   *
   * @param twinNames receives the binary name of each emitted specific record class
   * @param reached receives the fqns of every message in this root's graph
   * @param alreadyEmitted the fqns earlier roots covered
   */
  private void emitRoot(
      ProtoFile file,
      Message root,
      FileTable table,
      Formatter formatter,
      List<CodeGeneratorResponse.File> out,
      Set<String> twinNames,
      Set<String> reached,
      Set<String> alreadyEmitted,
      boolean logicalTypes,
      boolean nativeAvro) {

    // The reachable type graph (the registry) drives the whole .avsc document. A shape with no Avro
    // mapping fails the run rather than silently dropping this root's Avro output.
    final String schema;
    final AvroRegistry registry;
    try {
      registry = AvroRegistry.build(file, root, table, logicalTypes, oneofValueUnions);
      schema = AvroSchemaGenerator.pretty(AvroSchemaGenerator.document(file, root, registry));
    } catch (AvroUnsupportedException e) {
      throw new IllegalStateException(
          file.fileName()
              + ": message "
              + root.name()
              + " has no Avro mapping ("
              + e.getMessage()
              + "); set `option (recordbuf.avro) = RECORDBUF_AVRO_OFF;` on the file or pass"
              + " avro=off to generate it without the Avro bridge",
          e);
    }
    if (schema.isEmpty()) {
      return;
    }

    reached.addAll(registry.protoFqns());
    if (alreadyEmitted.contains(registry.fqnOf(root))) {
      return;
    }
    recordDefinitions(file, root, schema);

    // Every reachable message gets the complete .avsc (the whole reachable graph in one document),
    // named after its specific record.
    String rootFqn = registry.fqnOf(root);
    String avroNsPath = registry.documentNamespace().replace('.', '/');
    for (String fqn : registry.protoFqns()) {
      Message m = registry.messageOf(fqn);
      if (m == null) {
        continue;
      }
      String name = registry.nameOf(fqn);
      if (name == null) {
        continue;
      }
      String avsc = AvroSchemaGenerator.pretty(AvroSchemaGenerator.document(file, m, registry));
      String dir = avroNsPath.isEmpty() ? "" : avroNsPath + "/";
      String base =
          fqn.equals(rootFqn) ? root.name() : AvroSchemaGenerator.specificRecordName(m.name());
      out.add(GeneratedFiles.file(dir + base + "AvroSchema.avsc", avsc));
    }
    if (nativeAvro) {
      emitNative(file, root, formatter, out, twinNames, registry, schema);
    } else {
      emitWrappers(file, root, formatter, out, twinNames, registry, schema);
    }
  }

  /**
   * Native mode: the specific classes Avro's {@code SpecificCompiler} generates over the document,
   * and a converter per message.
   */
  private void emitNative(
      ProtoFile file,
      Message root,
      Formatter formatter,
      List<CodeGeneratorResponse.File> out,
      Set<String> twinNames,
      AvroRegistry registry,
      String schema) {
    // Generate the specific records in-process with Avro's SpecificCompiler over the just-emitted
    // .avsc, and emit each as a response file: same output dir, same protoc invocation, no
    // build-system task. The document's every named record compiles to a specific class (the root
    // record, every reachable record, and the shared records); each is emitted as a response file
    // at its declared package. A generation failure fails the run: a graph that compiles to
    // nothing would otherwise leave its converters pointing at classes that do not exist.
    final List<SpecificFile> specifics;
    try {
      specifics = specificGenerator.generate(schema);
    } catch (IOException | RuntimeException generationFailed) {
      throw new IllegalStateException(
          file.fileName()
              + ": message "
              + root.name()
              + " failed Avro specific-class generation ("
              + generationFailed.getMessage()
              + ")",
          generationFailed);
    }
    for (SpecificFile specific : specifics) {
      // The recordbuf output router keeps a response file's dotted name dotted (it does NOT
      // split dotted segments into subdirs), so route as a SLASHED package path.
      out.add(
          GeneratedFiles.file(
              GeneratedFiles.javaPath(specific.packageName(), specific.className()),
              specific.source()));
      if (specific.isRecord()) {
        twinNames.add(specific.binaryName());
      }
    }
    // Each bridged record gets its <Record>AvroConverter in its own .rec package. It refers to the
    // sibling specific records, and to the converters of message-typed fields, by FQN. The root
    // converter is the consumer entry point.
    for (String fqn : registry.protoFqns()) {
      Message m = registry.messageOf(fqn);
      if (m == null) {
        continue;
      }
      String name = registry.nameOf(fqn);
      String mRecordPkg = registry.recordPackageOf(fqn);
      String specPkg = registry.namespaceOf(fqn);
      if (name == null || mRecordPkg == null || specPkg == null) {
        continue;
      }
      String converterName = AvroSchemaGenerator.specificRecordName(m.name()) + "Converter";
      String converterSource =
          AvroConverterSourceMapping.generate(
              m.name(), file.fileName(), m, name, specPkg, mRecordPkg, registry, formatter);
      out.add(
          GeneratedFiles.file(GeneratedFiles.javaPath(mRecordPkg, converterName), converterSource));
    }
  }

  /**
   * Wrapper mode: a wrapper class per message of the graph and a carrier class per other named
   * record of the document, all built from the schemas of the same parsed document native mode
   * compiles. {@code SpecificCompiler} does not run.
   */
  private static void emitWrappers(
      ProtoFile file,
      Message root,
      Formatter formatter,
      List<CodeGeneratorResponse.File> out,
      Set<String> twinNames,
      AvroRegistry registry,
      String schema) {
    Map<String, Schema> types = namedTypes(new ObjectMapper().readTree(schema));
    Set<String> messageClasses = new HashSet<>();
    for (String fqn : registry.protoFqns()) {
      Message m = registry.messageOf(fqn);
      String name = registry.nameOf(fqn);
      String namespace = registry.namespaceOf(fqn);
      if (m == null || name == null || namespace == null) {
        continue;
      }
      String fullName = ValueCoders.fullName(namespace, name);
      Schema record = types.get(fullName);
      if (record == null) {
        throw new IllegalStateException(
            file.fileName()
                + ": the Avro document of "
                + root.name()
                + " does not define "
                + fullName);
      }
      out.add(
          GeneratedFiles.file(
              GeneratedFiles.javaPath(namespace, name),
              WrapperSourceMapping.generate(
                  m,
                  file.fileName(),
                  TypeRef.named(namespace, name),
                  registry,
                  record,
                  types,
                  formatter)));
      messageClasses.add(fullName);
      twinNames.add(fullName);
    }
    for (Map.Entry<String, Schema> named : types.entrySet()) {
      if (messageClasses.contains(named.getKey())) {
        continue;
      }
      Schema carrier = named.getValue();
      if (carrier.getType() != Schema.Type.RECORD) {
        throw new IllegalStateException(
            file.fileName()
                + ": the Avro document of "
                + root.name()
                + " defines "
                + named.getKey()
                + ", a "
                + carrier.getType()
                + ", which has no wrapper-mode class");
      }
      String namespace = carrier.getNamespace() == null ? "" : carrier.getNamespace();
      out.add(
          GeneratedFiles.file(
              GeneratedFiles.javaPath(namespace, carrier.getName()),
              CarrierSourceMapping.generate(
                  file.fileName(),
                  TypeRef.named(namespace, carrier.getName()),
                  carrier,
                  formatter)));
      twinNames.add(named.getKey());
    }
  }

  /**
   * Record every named type {@code schema} defines and fail when an earlier document of this
   * request defined the same full name differently: the class is emitted once, so the later
   * document would silently compile against the earlier schema.
   */
  private void recordDefinitions(ProtoFile file, Message root, String schema) {
    JsonNode document = new ObjectMapper().readTree(schema);
    List<JsonNode> definitions = new ArrayList<>();
    document.get("types").forEach(definitions::add);
    definitions.add(document.get("message"));
    for (JsonNode definition : definitions) {
      String namespace = definition.path("namespace").asString("");
      String name = definition.get("name").asString();
      String fullName = namespace.isEmpty() ? name : namespace + "." + name;
      Definition current = new Definition(file.fileName(), definition.toString());
      Definition first = definitionsByFullName.putIfAbsent(fullName, current);
      if (first != null && !first.canonicalJson().equals(current.canonicalJson())) {
        throw new IllegalStateException(
            "Avro type "
                + fullName
                + " is defined differently by "
                + first.fileName()
                + " and "
                + file.fileName()
                + " (message "
                + root.name()
                + "): a class is generated once per request, so the two definitions cannot both be"
                + " honored. The two files reach the type with different Avro settings (for"
                + " example avro_logical_types) or declare it differently; make them agree, or"
                + " set `option (recordbuf.avro) = RECORDBUF_AVRO_OFF;` on one of the files or"
                + " pass avro=off to generate it without the Avro bridge");
      }
    }
  }

  /**
   * The native-image needs of the Avro output for {@code file}: Avro's {@code SpecificData} finds
   * each record twin by name and instantiates it, so its constructors are registered for
   * reflection, and a twin builds a {@code SpecificDatumReader} in its static initializer, which
   * holds a build-time thread, so each twin is initialized at run time. The twins are named one by
   * one: native-image's package form would also initialize every subpackage and every other class
   * in the package, which may be the project's own.
   */
  @Override
  public NativeImageHints nativeImageHints(ProtoFile file, BridgeContext ctx) {
    SortedSet<String> twins = twinsByFile.getOrDefault(file.fileName(), new TreeSet<>());
    // A wrapper and a carrier hold the SCHEMA$ and MODEL$ that SpecificData reads by reflection.
    return ctx.avroMode() == PluginParameters.AvroMode.NATIVE
        ? NativeImageHints.of(twins, twins)
        : NativeImageHints.of(twins, twins, twins);
  }

  /**
   * The recordbuf record package for this file: {@link ProtoFile#javaPackage()} — which {@link
   * bijnagte.recordbuf.plugin.model.FileTable} has already resolved with the run-wide {@code
   * package_suffix} (e.g. {@code .rec}) applied. The converter lives in this same package, keeping
   * the record type resolvable as a short name.
   */
  public static String recordPkg(ProtoFile file) {
    return file.hasJavaPackage() ? file.javaPackage() : file.protoPackage();
  }

  /**
   * One specific-record class generated by {@code SpecificCompiler} (its declared package +
   * source).
   */
  record SpecificFile(String packageName, String className, String source) {

    /** The class's binary name (these are top-level classes). */
    String binaryName() {
      return packageName.isEmpty() ? className : packageName + "." + className;
    }

    /** Whether this is a record class (Avro also compiles enums and fixed types). */
    boolean isRecord() {
      return source.contains("extends org.apache.avro.specific.SpecificRecordBase");
    }
  }

  /**
   * Generate the specific classes for a document with Avro's own {@code SpecificCompiler}: write
   * the document to a temp {@code .avsc}, let Avro generate and compile every named record into a
   * temp dir, and read back each source. The classes live in their records' declared namespaces;
   * the caller emits each as a plain response file into the same output dir.
   */
  private static List<SpecificFile> generateSpecifics(String avscJson) throws IOException {
    Path tmp = Files.createTempDirectory("recordbuf-avro-bridge");
    try {
      Path avscPath = tmp.resolve("document.avsc");
      Files.writeString(avscPath, avscJson);
      Collection<Schema> documentTypes = documentSchemas(new ObjectMapper().readTree(avscJson));
      Path outDir = tmp.resolve("generated");
      Files.createDirectories(outDir);
      for (Schema type : documentTypes) {
        new SpecificCompiler(type).compileToDestination(avscPath.toFile(), outDir.toFile());
      }
      // SpecificCompiler writes every named record in the document as a top-level class
      // (<namespace-as-path>/<Name>.java) -- the root, every reachable record, and the shared
      // unknown-field entry record. Collect ALL of them: the records reference each other (a
      // record's unknown-fields trailer references the entry record), so emitting only the root
      // would leave its references dangling.
      List<SpecificFile> files = new ArrayList<>();
      try (var walk = Files.walk(outDir)) {
        for (Path p :
            walk.filter(q -> q.getFileName().toString().endsWith(".java")).sorted().toList()) {
          String source = nullUnmarked(stableConversionOrder(Files.readString(p)));
          files.add(
              new SpecificFile(
                  declaredPackage(source),
                  p.getFileName().toString().replace(".java", ""),
                  source));
        }
      }
      if (files.isEmpty()) {
        throw new IllegalStateException("SpecificCompiler produced no classes for " + avscPath);
      }
      return files;
    } finally {
      try (var walk = Files.walk(tmp)) {
        walk.sorted(Comparator.reverseOrder())
            .forEach(p -> {
              try {
                Files.deleteIfExists(p);
              } catch (IOException ignoredCleanup) {
                // best-effort temp cleanup
              }
            });
      } catch (IOException ignoredWalk) {
        // best-effort temp cleanup
      }
    }
  }

  /**
   * Reorder the {@code MODEL$.addLogicalTypeConversion(...)} lines of an emitted specific-record
   * source into lexicographic order. Avro's {@code SpecificCompiler} collects the conversions the
   * document uses in a hash set (keyed by conversion class name) and its template emits them in
   * that set's iteration order, scrambled relative to the schema. The registration order is
   * semantically irrelevant (each call only registers a converter on the generated {@code
   * SpecificData} instance), so sorting pins the generated source byte-for-byte and keeps it stable
   * if an Avro version changes how the set is collected.
   *
   * @param source the specific-record source as emitted by {@code SpecificCompiler}
   * @return the source with every run of conversion-registration lines sorted
   */
  static String stableConversionOrder(String source) {
    List<String> lines = new ArrayList<>(List.of(source.split("\n", -1)));
    for (int i = 0; i < lines.size(); ) {
      if (!isConversionCall(lines.get(i))) {
        i++;
        continue;
      }
      int end = i;
      while (end < lines.size() && isConversionCall(lines.get(end))) {
        end++;
      }
      List<String> run = new ArrayList<>(lines.subList(i, end));
      run.sort(String::compareTo);
      lines.subList(i, end).clear();
      lines.addAll(i, run);
      i = end;
    }
    return String.join("\n", lines);
  }

  /**
   * Marks a specific class {@code @NullUnmarked}. {@code SpecificCompiler} writes no nullness
   * annotations, but its class can share a {@code @NullMarked} package with the records (no package
   * suffix), where a null checker would read every setter parameter as non-null.
   */
  static String nullUnmarked(String source) {
    return source.replaceFirst(
        "(?m)^@org\\.apache\\.avro\\.specific\\.AvroGenerated$",
        "@org.jspecify.annotations.NullUnmarked\n$0");
  }

  /** The MODEL$ conversion-registration call in a generated specific record, at any indentation. */
  private static boolean isConversionCall(String line) {
    return line.stripLeading().startsWith("MODEL$.addLogicalTypeConversion(");
  }

  /**
   * Parse a {@code .avsc} document ({@code {protocol, namespace, types[], message}}) into its root
   * schema, with every type it defines registered in the parser. Names resolve once the whole
   * document is read, not per definition: a type may reference one defined later in {@code types}
   * (a mutual cycle, or a nested type that references the root message, which is parsed last). A
   * definition that is parsed alone and references a later one fails with {@code Undefined schema}.
   *
   * @param doc the parsed document
   * @return the parsed root schema
   */
  public static Schema parseDocument(JsonNode doc) {
    return new Document(doc).root;
  }

  /**
   * Every named type a {@code .avsc} document defines, parsed as {@link #parseDocument} does. A
   * type that no field of the root reaches (a nested message that is declared but never used) is
   * still a record of the graph with a converter, so its class is generated too.
   *
   * @param doc the parsed document
   * @return the document's named schemas, the root among them
   */
  static Collection<Schema> documentSchemas(JsonNode doc) {
    return new Document(doc).types.values();
  }

  /**
   * Every named type a {@code .avsc} document defines by full name, parsed as {@link
   * #parseDocument} does, so a wrapper's {@code SCHEMA$} is the schema native mode compiles.
   */
  static Map<String, Schema> namedTypes(JsonNode doc) {
    return new TreeMap<>(new Document(doc).types);
  }

  /**
   * A parsed {@code .avsc} document. Its types refer to each other by name in any order, and a type
   * can be defined more than once. Only the newest Avro parsers accept that, so each definition is
   * moved to where its type is first used, and every later use is the name.
   */
  private static final class Document {
    private final Map<String, JsonNode> pending = new LinkedHashMap<>();
    private final Set<String> defined = new HashSet<>();
    private final Schema root;
    private final Map<String, Schema> types;

    Document(JsonNode doc) {
      for (JsonNode type : doc.get("types")) {
        pending.put(fullName(type, ""), type);
      }
      Schema.Parser parser = new Schema.Parser();
      this.root = parser.parse(resolved(doc.get("message"), "").toString());
      while (!pending.isEmpty()) {
        // A type nothing above refers to.
        JsonNode type = pending.values().iterator().next();
        parser.parse(resolved(type, "").toString());
      }
      this.types = parser.getTypes();
    }

    /** {@code schema} with the definition of each pending type in place of its first reference. */
    private JsonNode resolved(JsonNode schema, String namespace) {
      if (schema.isString()) {
        String name = schema.stringValue();
        JsonNode definition = pending.get(qualified(name, namespace));
        return definition == null ? schema : resolved(definition, "");
      }
      if (schema.isArray()) {
        ArrayNode union = JsonNodeFactory.instance.arrayNode();
        schema.forEach(branch -> union.add(resolved(branch, namespace)));
        return union;
      }
      ObjectNode copy = (ObjectNode) schema.deepCopy();
      String inner = namespace;
      if (schema.has("name")) {
        String fullName = fullName(schema, namespace);
        if (!defined.add(fullName)) {
          return JsonNodeFactory.instance.stringNode(fullName);
        }
        pending.remove(fullName);
        inner = fullName.substring(0, Math.max(0, fullName.lastIndexOf('.')));
      }
      for (String key : List.of("items", "values")) {
        if (schema.has(key)) {
          copy.set(key, resolved(schema.get(key), inner));
        }
      }
      if (schema.has("fields")) {
        for (JsonNode field : copy.get("fields")) {
          ((ObjectNode) field).set("type", resolved(field.get("type"), inner));
        }
      }
      return copy;
    }

    private static String fullName(JsonNode type, String namespace) {
      return qualified(
          type.get("name").stringValue(),
          type.has("namespace") ? type.get("namespace").stringValue() : namespace);
    }

    private static String qualified(String name, String namespace) {
      return name.contains(".") || namespace.isEmpty() ? name : namespace + "." + name;
    }
  }

  /** The package a generated specific class declares (its first {@code package <ns>;} line). */
  private static String declaredPackage(String source) {
    // The generated source may open with a license-header comment; scan lines until the package
    // clause, stopping at the first declaration if a package clause never appears (default
    // package).
    int cursor = 0;
    while (cursor < source.length()) {
      int eol = source.indexOf('\n', cursor);
      eol = eol < 0 ? source.length() : eol;
      String t = source.substring(cursor, eol).trim();
      if (t.startsWith("package ")) {
        int semi = t.indexOf(';');
        return semi > 0 ? t.substring("package ".length(), semi).trim() : "";
      }
      if (t.startsWith("public ")) {
        break;
      }
      cursor = eol + 1;
    }
    return "";
  }
}
