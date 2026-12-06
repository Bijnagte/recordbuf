package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.types.TypeRefs;

/**
 * The runtime-format expressions the codec writers share: a format value ({@code
 * recordbuf.java_type}, {@code key_java_type}, {@code value_java_type}) is parsed from, and written
 * as, its canonical wire string through the runtime format registry.
 */
final class FormatConversions {

  private FormatConversions() {}

  /** The named Java type a format field holds ({@code recordbuf.java_type}). */
  private static String formatJavaType(Field f) {
    if (f.shape() instanceof FieldShape.Scalar scalar && scalar.formatJavaType() != null) {
      return scalar.formatJavaType();
    }
    throw new IllegalStateException("field " + f.name() + " is not a format field");
  }

  /**
   * The decode expression for a format field: parse the raw wire string into the named type through
   * the runtime format registry.
   */
  static RawExpr formatParse(Field f, RawExpr rawValue) {
    return J.raw(
        "@T0.parse(@T1.format(@T2.class), @E3)",
        TypeRefs.VIOLATION_COLLECTOR,
        TypeRefs.FORMAT_REGISTRY,
        TypeRef.of(formatJavaType(f)),
        rawValue);
  }

  /**
   * The encode/size expression for a format field: format the named value into its canonical wire
   * string through the runtime format registry.
   */
  static RawExpr formatWrite(Field f, RawExpr valueExpr) {
    return J.raw(
        "@T0.format(@T1.class).format(@E2)",
        TypeRefs.FORMAT_REGISTRY,
        TypeRef.of(formatJavaType(f)),
        valueExpr);
  }

  /** The parse of a raw wire string into the named format type, for a map key or value. */
  static RawExpr formatParse(String javaType, RawExpr rawValue) {
    return J.raw(
        "@T0.parse(@T1.format(@T2.class), @E3)",
        TypeRefs.VIOLATION_COLLECTOR,
        TypeRefs.FORMAT_REGISTRY,
        TypeRef.of(javaType),
        rawValue);
  }

  /** The canonical wire string of a named format value, for a map key or value. */
  static RawExpr formatWrite(String javaType, RawExpr valueExpr) {
    return J.raw(
        "@T0.format(@T1.class).format(@E2)",
        TypeRefs.FORMAT_REGISTRY,
        TypeRef.of(javaType),
        valueExpr);
  }

  /**
   * The size expression for a format field: asks the format for the rendered string's byte count
   * without rendering it — a fixed-size format (UUID, ULID) answers with a constant, so the sizing
   * pass never formats the value.
   */
  static RawExpr formatWireBytes(Field f, RawExpr valueExpr) {
    return J.raw(
        "@T0.format(@T1.class).wireBytes(@E2)",
        TypeRefs.FORMAT_REGISTRY,
        TypeRef.of(formatJavaType(f)),
        valueExpr);
  }
}
