package bijnagte.recordbuf.plugin.writer;

import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * The GraphQL names of a file's generated schema: type names (KTD6), their validity and collisions,
 * the scalar a proto scalar maps to (KTD7), and the file's output names.
 *
 * <ul>
 *   <li>A top-level message or enum keeps its proto name; a nested type joins its outer names
 *       ({@code Outer.Inner} → {@code OuterInner}).
 *   <li>A oneof union is {@code <Message><Oneof>}, a wrapper case {@code <Message><Oneof><Case>},
 *       and a map entry {@code <Message><Field>Entry}.
 * </ul>
 */
public final class GraphQlNames {

  private static final Pattern NAME = Pattern.compile("[_A-Za-z][_0-9A-Za-z]*");

  /** Enum values GraphQL reserves: they cannot name an enum value. */
  private static final Set<String> RESERVED_ENUM_VALUES = Set.of("true", "false", "null");

  /**
   * Type names a generated type cannot take: the built-in scalars, the scalars the runtime declares
   * once for every file, and the root operation types the app writes.
   */
  private static final Set<String> RESERVED_TYPE_NAMES =
      Set.of(
          "Int",
          "Float",
          "String",
          "Boolean",
          "ID",
          "Long",
          "DateTime",
          "Duration",
          "Bytes",
          "JSON",
          "Query",
          "Mutation",
          "Subscription");

  private GraphQlNames() {}

  /** The GraphQL name of a type declared at {@code path}, outermost proto name first. */
  static String typeName(List<String> path) {
    return path.stream().map(JavaNames::cap).collect(Collectors.joining());
  }

  /** The upper-camel form of a proto name, as a suffix of a derived type name. */
  static String pascal(String protoName) {
    return JavaNames.cap(JavaNames.camel(protoName));
  }

  /**
   * The GraphQL name of the message or enum with proto FQN {@code protoFqn}, which may be declared
   * in another file of the request.
   *
   * @throws IllegalStateException when no file of the request declares the type
   */
  // A proto FQN has no empty segments, so split's drop-trailing-empties behavior is moot here.
  @SuppressWarnings("StringSplitter")
  static String typeNameOf(FileTable table, String protoFqn) {
    String fileName = table.fileNameOf(protoFqn);
    FileDescriptorProto file = fileName == null ? null : table.byName(fileName);
    if (file == null) {
      throw new IllegalStateException(
          "GraphQL: type \"" + protoFqn + "\" is not declared in any file of this request");
    }
    String pkg = file.getPackage();
    String relative = pkg.isEmpty() ? protoFqn : protoFqn.substring(pkg.length() + 1);
    return typeName(List.of(relative.split("\\.")));
  }

  /**
   * Fails generation when {@code name} is not a valid GraphQL name or starts with the reserved
   * {@code __}.
   *
   * @param what what the name is for, for the message
   */
  static void requireName(String name, String what) {
    if (!NAME.matcher(name).matches()) {
      throw new IllegalStateException(
          "GraphQL: "
              + what
              + " \""
              + name
              + "\" is not a valid GraphQL name ([_A-Za-z][_0-9A-Za-z]*)");
    }
    if (name.startsWith("__")) {
      throw new IllegalStateException(
          "GraphQL: " + what + " \"" + name + "\" starts with \"__\", which GraphQL reserves");
    }
  }

  /**
   * Fails generation when {@code name} is a GraphQL built-in, a scalar the runtime declares, a root
   * operation type, or an underscore-prefixed name (the federation types {@code _Entity}, {@code
   * _Service} and {@code _Any} are among those).
   *
   * @param origin what the type is generated for, for the message
   */
  static void requireNotReservedType(String name, String origin) {
    if (RESERVED_TYPE_NAMES.contains(name) || name.startsWith("_")) {
      throw new IllegalStateException(
          "GraphQL: the type name \""
              + name
              + "\" of "
              + origin
              + " is reserved (a built-in or shared GraphQL type, a root operation type or a"
              + " federation type); rename the message or enum, or the oneof or field it is named"
              + " after");
    }
  }

  /** Fails generation when {@code name} cannot name an enum value. */
  static void requireEnumValue(String name, String what) {
    requireName(name, what);
    if (RESERVED_ENUM_VALUES.contains(name)) {
      throw new IllegalStateException(
          "GraphQL: "
              + what
              + " \""
              + name
              + "\" is reserved: an enum value cannot be named true, false or null");
    }
  }

  /**
   * The GraphQL scalar of a proto scalar, as the Jackson surface renders it: the int32 family is
   * {@code Int} and the int64 family {@code Long}, both as the signed bit pattern.
   *
   * @throws IllegalStateException for a token that is not a proto scalar
   */
  static String scalarOf(String protoScalar) {
    return switch (protoScalar) {
      case "int32", "uint32", "fixed32", "sfixed32", "sint32" -> "Int";
      case "int64", "uint64", "fixed64", "sfixed64", "sint64" -> "Long";
      case "float", "double" -> "Float";
      case "bool" -> "Boolean";
      case "string" -> "String";
      case "bytes" -> "Bytes";
      default ->
          throw new IllegalStateException(
              "GraphQL: no GraphQL type for proto scalar \"" + protoScalar + "\"");
    };
  }

  /**
   * The Java types {@link #scalarOfJavaType} gives a scalar, and so the only valid names for the
   * {@code graphql_plain_types} opt-out. Keep it in step with the switch below.
   */
  public static final Set<String> SCALAR_JAVA_TYPES =
      Set.of(
          "java.time.LocalDate",
          "java.time.LocalTime",
          "java.time.LocalDateTime",
          "java.time.Instant",
          "java.time.OffsetDateTime",
          "java.time.Duration",
          "java.math.BigDecimal",
          "java.math.BigInteger");

  /**
   * The GraphQL scalar for a {@code recordbuf.java_type} format field of the given Java type, or
   * {@code null} when the type stays a {@code String}. The value still travels as the string the
   * format renders, so the scalars only give clients a more precise type: {@code Date}, {@code
   * LocalTime}, {@code LocalDateTime}, {@code DateTime} (an instant or an offset date-time, both
   * RFC 3339), {@code Duration}, {@code DecimalString} and {@code IntegerString}.
   */
  static @Nullable String scalarOfJavaType(String javaType) {
    return switch (javaType) {
      case "java.time.LocalDate" -> "Date";
      case "java.time.LocalTime" -> "LocalTime";
      case "java.time.LocalDateTime" -> "LocalDateTime";
      case "java.time.Instant", "java.time.OffsetDateTime" -> "DateTime";
      case "java.time.Duration" -> "Duration";
      case "java.math.BigDecimal" -> "DecimalString";
      case "java.math.BigInteger" -> "IntegerString";
      default -> null;
    };
  }

  /**
   * The file's name without directory and extension: {@code petstore/v1/pet.proto} → {@code pet}.
   */
  static String fileStem(String protoFileName) {
    String stem = protoFileName;
    int slash = stem.lastIndexOf('/');
    if (slash >= 0) stem = stem.substring(slash + 1);
    int dot = stem.indexOf('.');
    return dot >= 0 ? stem.substring(0, dot) : stem;
  }

  /** The simple name of the file's generated wiring class: {@code <FileStem>GraphQlWiring}. */
  static String wiringClassName(ProtoFile file) {
    String stem = fileStem(file.fileName()).replaceAll("[^A-Za-z0-9_]", "_");
    String name = pascal(stem);
    if (name.isEmpty() || Character.isDigit(name.charAt(0))) {
      name = "_" + name;
    }
    return name + "GraphQlWiring";
  }

  /**
   * The response path of the file's schema: {@code graphql/<java package
   * path>/<FileStem>.graphqls}.
   */
  public static String schemaPath(ProtoFile file) {
    String pkg = file.javaPackage().replace('.', '/');
    return "graphql/" + (pkg.isEmpty() ? "" : pkg + "/") + fileStem(file.fileName()) + ".graphqls";
  }

  /** The response path of the file's wiring class source. */
  public static String wiringPath(ProtoFile file) {
    String pkg = file.javaPackage().replace('.', '/');
    return (pkg.isEmpty() ? "" : pkg + "/") + wiringClassName(file) + ".java";
  }

  /** Claims each GraphQL type name once per file; a second claim fails generation. */
  static final class TypeNames {
    private final Map<String, String> origins = new HashMap<>();

    /**
     * Claims {@code name} for {@code origin}.
     *
     * @throws IllegalStateException when the name is invalid or reserved, or another type already
     *     holds it
     */
    void claim(String name, String origin) {
      requireName(name, "type name of " + origin);
      requireNotReservedType(name, origin);
      String earlier = origins.putIfAbsent(name, origin);
      if (earlier != null) {
        throw new IllegalStateException(
            "GraphQL: "
                + earlier
                + " and "
                + origin
                + " both map to the GraphQL type name \""
                + name
                + "\"");
      }
    }
  }
}
