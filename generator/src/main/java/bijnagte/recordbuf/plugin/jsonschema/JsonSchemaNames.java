package bijnagte.recordbuf.plugin.jsonschema;

import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.ArrayList;
import java.util.List;

/**
 * The names a JSON Schema file uses: where it is written, what each message or enum is called under
 * {@code $defs}, and the relative reference from one file's schema to another's.
 *
 * <p>A {@code $defs} entry is named by the type's proto path inside its file, outermost name first,
 * joined with dots: {@code Pet}, {@code Order.Line}. That is unique within a file and needs no
 * escaping in a JSON pointer.
 */
public final class JsonSchemaNames {

  /** The directory the generator writes schemas under, away from the Java sources. */
  static final String ROOT = "jsonschema/";

  private JsonSchemaNames() {}

  /**
   * The response path of a file's schema: {@code jsonschema/<java package
   * path>/<FileStem>.schema.json}.
   */
  public static String schemaPath(ProtoFile file) {
    return schemaPath(file.javaPackage(), file.fileName());
  }

  private static String schemaPath(String javaPackage, String protoFileName) {
    String pkg = javaPackage.replace('.', '/');
    return ROOT
        + (pkg.isEmpty() ? "" : pkg + "/")
        + JavaNames.fileStem(protoFileName)
        + ".schema.json";
  }

  /** The {@code $defs} name of a type declared at {@code path}, outermost proto name first. */
  static String defName(List<String> path) {
    return String.join(".", path);
  }

  /** The {@code $defs} name of the input definition beside the output definition {@code name}. */
  static String inputName(String name) {
    return name + "Input";
  }

  /** The {@code $defs} name of the input definition of the message {@code protoFqn}. */
  static String inputNameOf(FileTable table, String protoFqn) {
    return inputName(defNameOf(table, protoFqn));
  }

  /**
   * The {@code $defs} name of the message or enum with proto FQN {@code protoFqn}, which may be
   * declared in another file of the request.
   *
   * @throws IllegalStateException when no file of the request declares the type
   */
  static String defNameOf(FileTable table, String protoFqn) {
    FileDescriptorProto file = declaringFile(table, protoFqn);
    String pkg = file.getPackage();
    return pkg.isEmpty() ? protoFqn : protoFqn.substring(pkg.length() + 1);
  }

  /**
   * The request file that declares {@code protoFqn}.
   *
   * @throws IllegalStateException when no file of the request declares the type
   */
  static FileDescriptorProto declaringFile(FileTable table, String protoFqn) {
    String fileName = table.fileNameOf(protoFqn);
    FileDescriptorProto file = fileName == null ? null : table.byName(fileName);
    if (file == null) {
      throw new IllegalStateException(
          "JSON Schema: type \"" + protoFqn + "\" is not declared in any file of this request");
    }
    return file;
  }

  /** The response path of the schema of the (possibly foreign) file {@code file}. */
  static String schemaPathOf(FileTable table, FileDescriptorProto file) {
    return schemaPath(table.javaPackage(file), file.getName());
  }

  /**
   * The relative URI reference from the schema at {@code fromPath} to the schema at {@code toPath},
   * both response paths: {@code ../other/pkg/Other.schema.json}. Two paths in one directory give
   * the bare file name.
   */
  // A response path has no empty segments, so split's drop-trailing-empties behavior is moot here.
  @SuppressWarnings("StringSplitter")
  static String relativeRef(String fromPath, String toPath) {
    List<String> from = new ArrayList<>(List.of(fromPath.split("/")));
    from.remove(from.size() - 1);
    List<String> to = new ArrayList<>(List.of(toPath.split("/")));
    String target = to.remove(to.size() - 1);
    int common = 0;
    while (common < from.size() && common < to.size() && from.get(common).equals(to.get(common))) {
      common++;
    }
    StringBuilder out = new StringBuilder();
    for (int i = common; i < from.size(); i++) {
      out.append("../");
    }
    for (int i = common; i < to.size(); i++) {
      out.append(to.get(i)).append('/');
    }
    return out.append(target).toString();
  }
}
