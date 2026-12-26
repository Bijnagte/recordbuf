package bijnagte.recordbuf.plugin.nativeimage;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.bridge.NativeImageHints;
import bijnagte.recordbuf.plugin.core.GeneratedFiles;
import bijnagte.recordbuf.plugin.core.RecordSourceMapping;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Emits the GraalVM native-image metadata of one proto file, for a run with {@code native_image}
 * on. It is not a {@link bijnagte.recordbuf.plugin.bridge.FormatBridge}: it adds no format, only
 * the metadata a native image needs for the classes the other outputs generate.
 *
 * <p>Both files go to {@code META-INF/native-image/recordbuf-generated/<java package
 * path>/<FileStem>/}, a directory of its own per proto file, so the files of different protos never
 * collide on a class path. A build copies {@code META-INF/native-image/**} from the plugin output
 * into the resources, as it does the GraphQL schemas. Two files of one request that would write the
 * same directory (the same file stem in the same Java package) fail generation rather than silently
 * dropping one. An emitter serves one request.
 *
 * <p>{@code reachability-metadata.json} registers, with all declared constructors, methods and
 * fields, every generated message record: top-level and nested messages, the value records of
 * non-identity oneof cases, and the record of each map field's entries. Jackson and Bean Validation
 * read all three by reflection. The classes in the {@link NativeImageHints} a bridge reports are
 * registered with their constructors only. {@code native-image.properties} carries {@code
 * --initialize-at-run-time} for the classes the hints name.
 */
public final class NativeImageEmitter {

  private static final String ROOT = "META-INF/native-image/recordbuf-generated/";

  /** The proto file that owns each output directory emitted so far in this request. */
  private final Map<String, String> directoryOwners = new HashMap<>();

  /**
   * The metadata files for {@code file}: none when it generates no record and the hints name
   * nothing.
   *
   * @param hints the needs the file's enabled bridges reported
   * @throws IllegalStateException when another file of this request already wrote the directory
   */
  public List<CodeGeneratorResponse.File> emit(ProtoFile file, NativeImageHints hints) {
    SortedSet<String> records = new TreeSet<>();
    file.messages().forEach(message -> collectRecords(message, records));
    if (records.isEmpty() && hints.isEmpty()) {
      return List.of();
    }
    String directory = directory(file);
    String earlier = directoryOwners.putIfAbsent(directory, file.fileName());
    if (earlier != null) {
      throw new IllegalStateException(
          "native image: "
              + earlier
              + " and "
              + file.fileName()
              + " both generate "
              + directory
              + " (the same file name in the same Java package); give one of them another file"
              + " name or java_package");
    }
    List<CodeGeneratorResponse.File> files = new ArrayList<>();
    files.add(
        GeneratedFiles.file(
            directory + "reachability-metadata.json", reachabilityMetadata(records, hints)));
    if (!hints.runTimeInitClasses().isEmpty()) {
      files.add(
          GeneratedFiles.file(
              directory + "native-image.properties",
              "Args = --initialize-at-run-time="
                  + String.join(",", hints.runTimeInitClasses())
                  + "\n"));
    }
    return List.copyOf(files);
  }

  private static String directory(ProtoFile file) {
    String pkg = file.javaPackage().replace('.', '/');
    return ROOT + (pkg.isEmpty() ? "" : pkg + "/") + JavaNames.fileStem(file.fileName()) + "/";
  }

  /** Adds the binary name of {@code message}'s record and of every record nested in it. */
  private static void collectRecords(Message message, SortedSet<String> out) {
    TypeRef.Named type = message.type();
    out.add(binaryName(type));
    if (message.sealing() != null) {
      message.sealing().variants().forEach(variant -> out.add(binaryName(variant.type())));
    }
    for (Oneof oneof : message.oneofs()) {
      for (Field member : oneof.members()) {
        if (!oneof.isIdentity(member)) {
          out.add(binaryName(oneof.iface().sub(Oneof.valueRecordName(member))));
        }
      }
    }
    for (Field field : message.fields()) {
      if (field.isMap()) {
        out.add(binaryName(type.sub(RecordSourceMapping.mapEntryName(field))));
      }
    }
    message.nestedMessages().forEach(nested -> collectRecords(nested, out));
  }

  /** The class's binary name: the package, then the enclosing types joined with {@code $}. */
  private static String binaryName(TypeRef.Named type) {
    String nesting = String.join("$", type.enclosing()) + (type.enclosing().isEmpty() ? "" : "$");
    String simple = nesting + type.shortName();
    return type.pkg().isEmpty() ? simple : type.pkg() + "." + simple;
  }

  private static String reachabilityMetadata(SortedSet<String> records, NativeImageHints hints) {
    List<String> entries = new ArrayList<>();
    for (String record : records) {
      entries.add(entry(record, true, false));
    }
    for (String twin : hints.constructorReflectionTypes()) {
      entries.add(entry(twin, false, hints.staticFieldReflectionTypes().contains(twin)));
    }
    return "{\n  \"reflection\": [\n" + String.join(",\n", entries) + "\n  ]\n}\n";
  }

  private static String entry(String type, boolean everything, boolean staticFields) {
    StringBuilder entry = new StringBuilder();
    entry.append("    {\n      \"type\": \"").append(type).append("\",\n");
    entry.append("      \"allDeclaredConstructors\": true");
    if (everything) {
      entry.append(",\n      \"allDeclaredMethods\": true,\n      \"allDeclaredFields\": true");
    }
    if (staticFields) {
      entry.append(
          ",\n      \"fields\": [\n        {\"name\": \"MODEL$\"},\n        {\"name\": \"SCHEMA$\"}\n      ]");
    }
    return entry.append("\n    }").toString();
  }
}
