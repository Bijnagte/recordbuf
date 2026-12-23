package bijnagte.recordbuf.plugin.model;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.Descriptors.DescriptorValidationException;
import com.google.protobuf.Descriptors.FileDescriptor;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Index of the proto and Java type names of a run, built from the {@link FileDescriptorProto}s of
 * the entire request, including dependencies. It resolves a proto type name to the Java type
 * generated for it, using each file's java_package.
 */
public final class FileTable {
  private final Map<String, String> protoFqnToJavaFqn = new HashMap<>();
  private final Map<String, String> javaFqnToJavaPackage = new HashMap<>();
  private final Map<String, FileDescriptorProto> byFileName = new HashMap<>();
  private final Map<String, String> protoFqnToFileName = new HashMap<>();

  /** The name of each enum's zero constant, by proto name. */
  private final Map<String, String> enumZeroNames = new HashMap<>();

  /** The linked descriptors of the files asked for, and of what they import. */
  private final Map<String, FileDescriptor> linked = new HashMap<>();

  private final String packageSuffix;

  public FileTable() {
    this("");
  }

  /**
   * Construct with a normalized run-wide {@code package_suffix} (leading/ trailing dots stripped)
   * applied uniformly to every file's java package. An empty suffix is a no-op that leaves every
   * package byte-for-byte unchanged.
   */
  public FileTable(String packageSuffix) {
    this.packageSuffix = (packageSuffix == null) ? "" : packageSuffix;
  }

  public void addAll(List<FileDescriptorProto> files) {
    for (FileDescriptorProto file : files) {
      // Re-read so the recordbuf options are typed extensions for every reader of the table.
      FileDescriptorProto f = ProtoOptions.resolve(file);
      byFileName.put(f.getName(), f);
      String javaPkg = javaPackage(f);
      // Register every top-level and nested type of the file.
      registerFile(f, javaPkg);
    }
  }

  /** java FQN for a proto FQN, or null if unknown. */
  public @Nullable String javaFqn(String protoFqn) {
    return protoFqnToJavaFqn.get(protoFqn);
  }

  /**
   * The java package the type with the given java FQN is generated into (the owning file's java
   * package, suffix applied), or {@code null} if that type is not registered. The field-type loader
   * uses it to build a fully-typed {@code TypeRef.Named} for a referenced record/enum that lives in
   * another file.
   */
  public @Nullable String javaPackageOf(String javaFqn) {
    return javaFqnToJavaPackage.get(javaFqn);
  }

  /**
   * The request filename that declares the proto type with the given FQN, or null if not present.
   */
  public @Nullable String fileNameOf(String protoFqn) {
    return protoFqnToFileName.get(protoFqn);
  }

  /**
   * The linked descriptor of a file, which has the settings of its syntax or edition resolved. Its
   * imports come from this table.
   *
   * @throws IllegalArgumentException if an import is not in the table, or the file is not valid
   */
  FileDescriptor link(FileDescriptorProto file) {
    FileDescriptor known = linked.get(file.getName());
    if (known != null && known.toProto().equals(file)) {
      return known;
    }
    FileDescriptor[] imports =
        file.getDependencyList().stream()
            .map(name -> {
              FileDescriptorProto imported = byFileName.get(name);
              if (imported == null) {
                throw new IllegalArgumentException(
                    file.getName() + ": the imported file " + name + " is not in the request");
              }
              return link(imported);
            })
            .toArray(FileDescriptor[]::new);
    try {
      FileDescriptor descriptor = FileDescriptor.buildFrom(file, imports);
      linked.put(file.getName(), descriptor);
      return descriptor;
    } catch (DescriptorValidationException e) {
      throw new IllegalArgumentException(file.getName() + ": " + e.getMessage(), e);
    }
  }

  /** The file for a filename, or null if not present. */
  public @Nullable FileDescriptorProto byName(String fileName) {
    return byFileName.get(fileName);
  }

  /**
   * The Java package for a proto file: the declared {@code java_package} (or proto-package /
   * filename fallback), then the run-wide {@code package_suffix} composed on as the final segment —
   * e.g. suffix {@code .rec} on declared java_package {@code bijnagte.recordbuf.fixture} yields
   * {@code bijnagte.recordbuf.fixture.rec}. An absent/blank suffix is a no-op.
   */
  public String javaPackage(FileDescriptorProto f) {
    return applyPackageSuffix(rawJavaPackage(f), packageSuffix);
  }

  /** The declared Java package for {@code f} with NO suffix applied: the protobuf-java target. */
  public String javaPackageWithoutSuffix(FileDescriptorProto f) {
    return rawJavaPackage(f);
  }

  /**
   * The outer class protoc nests a file's top-level messages and enums in when {@code
   * java_multiple_files} is false (the default), or {@code null} when each type is a top-level
   * class. The name is {@code java_outer_classname} when set, else protoc's derivation from the
   * file name: the stem with non-alphanumerics removed, first letter capitalized, plus {@code
   * OuterClass}. The protobuf-java reference of a top-level message in such a file is {@code
   * <package>.<host>.<Message>}, not {@code <package>.<Message>}.
   */
  public @Nullable String protobufJavaHost(FileDescriptorProto f) {
    if (f.getOptions().getJavaMultipleFiles()) {
      return null;
    }
    if (f.getOptions().hasJavaOuterClassname()
        && !f.getOptions().getJavaOuterClassname().isBlank()) {
      return f.getOptions().getJavaOuterClassname();
    }
    String stem = f.getName();
    int slash = stem.lastIndexOf('/');
    if (slash >= 0) {
      stem = stem.substring(slash + 1);
    }
    int dot = stem.indexOf('.');
    if (dot >= 0) {
      stem = stem.substring(0, dot);
    }
    StringBuilder host = new StringBuilder();
    for (int i = 0; i < stem.length(); i++) {
      char c = stem.charAt(i);
      if (Character.isLetterOrDigit(c)) {
        host.append(c);
      }
    }
    if (host.isEmpty()) {
      return "OuterClass";
    }
    host.setCharAt(0, Character.toUpperCase(host.charAt(0)));
    return host + "OuterClass";
  }

  // --- internals ---

  /**
   * Compose a java package with the run-wide suffix. A blank suffix is a no-op (byte-for-byte
   * unchanged). Otherwise the suffix becomes the final path segment: {@code nativePkg + "." +
   * suffix}. If the base is empty, the bare suffix is the package.
   */
  public static String applyPackageSuffix(@Nullable String base, @Nullable String suffix) {
    // A blank on either side is a no-op; a null/empty side is normalised to
    // the empty string (the "no package" sentinel, matching rawJavaPackage).
    if (base == null || base.isEmpty()) {
      base = "";
    }
    if (suffix == null || suffix.isEmpty()) {
      suffix = "";
    }
    if (suffix.isEmpty()) {
      return base;
    }
    if (base.isEmpty()) {
      return suffix;
    }
    return base + "." + suffix;
  }

  /** The declared Java package for {@code f} with NO suffix applied. */
  private static String rawJavaPackage(FileDescriptorProto f) {
    if (f.getOptions().hasJavaPackage() && !f.getOptions().getJavaPackage().isBlank()) {
      return f.getOptions().getJavaPackage();
    }
    String p = f.getPackage();
    if (!p.isBlank()) {
      return p;
    }
    // Fall back to file stem.
    String stem = f.getName();
    int slash = stem.lastIndexOf('/');
    if (slash >= 0) {
      stem = stem.substring(slash + 1);
    }
    int dot = stem.indexOf('.');
    if (dot >= 0) {
      stem = stem.substring(0, dot);
    }
    return stem;
  }

  private void registerFile(FileDescriptorProto f, String javaPkg) {
    String protoPkg = f.getPackage();
    String scope = protoPkg.isBlank() ? "" : protoPkg;
    for (DescriptorProto m : f.getMessageTypeList()) {
      registerMessageTree(m, scope, javaPkg, javaPkg, f.getName());
    }
    for (EnumDescriptorProto e : f.getEnumTypeList()) {
      String protoFqn = join(scope, e.getName());
      String javaShort = JavaNames.cap(e.getName());
      String javaFqn = join(javaPkg, javaShort);
      protoFqnToJavaFqn.put(protoFqn, javaFqn);
      protoFqnToFileName.put(protoFqn, f.getName());
      javaFqnToJavaPackage.put(javaFqn, javaPkg);
      registerZeroName(protoFqn, e);
    }
  }

  private void registerZeroName(String protoFqn, EnumDescriptorProto e) {
    e.getValueList().stream()
        .filter(v -> v.getNumber() == 0)
        .findFirst()
        .ifPresent(v -> enumZeroNames.put(protoFqn, v.getName()));
  }

  /**
   * The name of the zero constant of an enum of the request.
   *
   * @param protoFqn the enum's proto name, with no leading dot
   * @return the name, or {@code null} for an unknown enum or one with no zero constant
   */
  public @Nullable String enumZeroName(String protoFqn) {
    return enumZeroNames.get(protoFqn);
  }

  private void registerMessageTree(
      DescriptorProto m, String protoScope, String javaScope, String javaPkg, String fileName) {
    String protoFqn = join(protoScope, m.getName());
    String javaShort = JavaNames.cap(m.getName());
    String javaFqn = join(javaScope, javaShort);
    protoFqnToJavaFqn.put(protoFqn, javaFqn);
    protoFqnToFileName.put(protoFqn, fileName);
    javaFqnToJavaPackage.put(javaFqn, javaPkg);

    // Nested types are scoped under their parent, in proto names and as nested Java types.
    String nestedProtoScope = protoFqn;
    String nestedJavaScope = javaFqn;
    for (DescriptorProto nested : m.getNestedTypeList()) {
      registerMessageTree(nested, nestedProtoScope, nestedJavaScope, javaPkg, fileName);
    }
    for (EnumDescriptorProto nested : m.getEnumTypeList()) {
      String pe = join(nestedProtoScope, nested.getName());
      String je = join(nestedJavaScope, JavaNames.cap(nested.getName()));
      protoFqnToJavaFqn.put(pe, je);
      protoFqnToFileName.put(pe, fileName);
      javaFqnToJavaPackage.put(je, javaPkg);
      registerZeroName(pe, nested);
    }
  }

  private static String join(String prefix, String suffix) {
    if (prefix == null || prefix.isBlank()) {
      return suffix;
    }
    if (suffix == null || suffix.isBlank()) {
      return prefix;
    }
    return prefix + "." + suffix;
  }
}
