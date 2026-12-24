package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.StaticBlock;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import org.apache.avro.Schema;

/**
 * What every generated Avro class, wrapper or carrier, declares the same way: the {@code SCHEMA$}
 * constant, the {@code MODEL$} that Avro's {@code SpecificData.getForClass} reads, the logical-type
 * conversions the model registers, and the schema and model accessors.
 */
final class AvroClassParts {

  /** The longest literal piece of the schema constant; class-file constants stop at 65535 bytes. */
  static final int SCHEMA_PIECE = 8_000;

  private static final String PIECE = "@S";

  private static final TypeRef.Named TIME_CONVERSIONS =
      TypeRef.named("org.apache.avro.data", "TimeConversions");

  private AvroClassParts() {}

  /**
   * {@code public static final Schema SCHEMA$}: the record's schema as Avro prints it, the same
   * text native mode's class holds, split into pieces under the class-file constant limit.
   */
  static Component schemaConstant(Schema schema) {
    String json = schema.toString();
    List<Object> pieces = new ArrayList<>();
    StringBuilder template = new StringBuilder("@T0.parseSchema(");
    pieces.add(AvroTypes.WRAPPER_VALUES);
    for (int start = 0; start < json.length(); start += SCHEMA_PIECE) {
      if (start > 0) {
        template.append(", ");
      }
      template.append(PIECE).append(pieces.size());
      pieces.add(json.substring(start, Math.min(json.length(), start + SCHEMA_PIECE)));
    }
    template.append(')');
    return J.field(AvroTypes.SCHEMA, "SCHEMA$")
        .public_()
        .static_()
        .final_()
        .initializer(J.raw(template.toString(), pieces.toArray()))
        .build();
  }

  /** {@code MODEL$}: a wrapper model that finds record classes through the class's own loader. */
  static Component modelField(TypeRef self) {
    return J.field(AvroTypes.SPECIFIC_DATA, "MODEL$")
        .private_()
        .static_()
        .final_()
        .initializer(J.raw("new @T0(@T1.class.getClassLoader())", AvroTypes.WRAPPER_MODEL, self))
        .build();
  }

  /**
   * The static block that registers the logical-type conversions of the schema's types, in a stable
   * order, or nothing when it uses no logical type.
   */
  static List<StaticBlock> conversions(Schema schema) {
    SortedMap<String, TypeRef.Named> conversions = conversionTypes(schema);
    if (conversions.isEmpty()) {
      return List.of();
    }
    List<Element> registrations = new ArrayList<>();
    conversions.forEach((name, type) ->
        registrations.add(J.expr("MODEL$.addLogicalTypeConversion(new @T0())", type)));
    return List.of(J.staticBlock(registrations.toArray(Element[]::new)));
  }

  /**
   * The conversion classes the model registers, by name. A static block's types do not join import
   * resolution on their own, so the file passes them as external references.
   */
  static SortedMap<String, TypeRef.Named> conversionTypes(Schema schema) {
    SortedMap<String, TypeRef.Named> conversions = new TreeMap<>();
    collect(schema, new IdentityHashMap<>(), conversions);
    return conversions;
  }

  private static void collect(
      Schema schema, Map<Schema, Boolean> seen, SortedMap<String, TypeRef.Named> out) {
    if (schema.getLogicalType() != null) {
      TypeRef.Named conversion = conversionOf(schema.getLogicalType().getName());
      out.put(conversion.fqn(), conversion);
    }
    switch (schema.getType()) {
      case RECORD -> {
        if (seen.put(schema, Boolean.TRUE) == null) {
          schema.getFields().forEach(field -> collect(field.schema(), seen, out));
        }
      }
      case UNION -> schema.getTypes().forEach(branch -> collect(branch, seen, out));
      case ARRAY -> collect(schema.getElementType(), seen, out);
      case MAP -> collect(schema.getValueType(), seen, out);
      default -> {}
    }
  }

  private static TypeRef.Named conversionOf(String logicalType) {
    return switch (logicalType) {
      case "timestamp-micros" -> TIME_CONVERSIONS.sub("TimestampMicrosConversion");
      case "date" -> TIME_CONVERSIONS.sub("DateConversion");
      case "time-micros" -> TIME_CONVERSIONS.sub("TimeMicrosConversion");
      case "local-timestamp-micros" -> TIME_CONVERSIONS.sub("LocalTimestampMicrosConversion");
      case "uuid" -> TypeRef.named("org.apache.avro", "Conversions").sub("UUIDConversion");
      default -> throw new IllegalStateException("no Avro conversion for " + logicalType);
    };
  }

  /** {@code getClassSchema()}, {@code getSchema()} and {@code getSpecificData()}. */
  static List<Method> accessors() {
    return List.of(
        J.method("getClassSchema")
            .public_()
            .static_()
            .returns(AvroTypes.SCHEMA)
            .body(J.ret("SCHEMA$"))
            .build(),
        J.method("getSchema")
            .override()
            .public_()
            .returns(AvroTypes.SCHEMA)
            .body(J.ret("SCHEMA$"))
            .build(),
        J.method("getSpecificData")
            .override()
            .public_()
            .returns(AvroTypes.SPECIFIC_DATA)
            .body(J.ret("MODEL$"))
            .build());
  }

  /** The class-level {@code @NullMarked}. */
  static Annotation nullMarked() {
    return J.annotation(AvroTypes.NULL_MARKED);
  }

  /**
   * The class-level {@code @SuppressWarnings}. The {@code get}, {@code put} and decode dispatch
   * tables are written arm by arm, one slot per arm; Error Prone's suggestion to rewrite an
   * all-assignment {@code switch} as a switch expression does not apply to them, and which tables
   * it fires on depends on whether an arm needs a local, not on the table's shape. {@code
   * "deprecation"} joins it for a class that may read a deprecated part of a record.
   */
  static Annotation suppressWarnings(boolean usesDeprecated) {
    return usesDeprecated
        ? J.suppressWarnings("RefactorSwitch", "deprecation")
        : J.suppressWarnings("RefactorSwitch");
  }
}
