package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.Param;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.Switch;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.core.GeneratedDocs;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.List;
import java.util.Set;
import org.apache.avro.Schema;

/**
 * Maps a named Avro record that is not a message to its carrier: a plain specific record that holds
 * the record's fields and answers the indexed {@code get} and {@code put}. The shared records (the
 * unknown-field entry, the oneof value wrappers, the dynamic-WKT envelope), the pair-entry records
 * of maps with a key that is not a string and the {@code Duration} and {@code Empty} records have
 * no recordbuf record of their own. They exist so Avro finds their classes by name, and as the
 * values an indexed {@code get} hands a datum writer. A wrapper's custom coders never allocate one.
 *
 * <p>A field is a primitive, a {@code CharSequence}, a {@code ByteBuffer} or, for a union, array,
 * map or record, a nullable {@code Object} holding Avro's base form of the value.
 */
final class CarrierSourceMapping {

  private static final TypeRef CHAR_SEQUENCE = TypeRef.named("java.lang", "CharSequence");
  private static final TypeRef INDEX_OUT_OF_BOUNDS =
      TypeRef.named("java.lang", "IndexOutOfBoundsException");

  private CarrierSourceMapping() {}

  /**
   * The source of a carrier.
   *
   * @param protoFile the {@code .proto} file whose document defines the record, for the header
   * @param carrier the class: the record's Avro namespace and name
   * @param schema the record's schema from the parsed document
   * @param formatter the source formatter
   */
  static String generate(
      String protoFile, TypeRef.Named carrier, Schema schema, Formatter formatter) {
    ClassSpec.Builder out =
        J.classType(carrier)
            .public_()
            .final_()
            .extend(AvroTypes.SPECIFIC_RECORD_BASE)
            .annotation(AvroClassParts.nullMarked())
            .annotation(AvroClassParts.suppressRefactorSwitch())
            .javadoc(
                GeneratedDocs.generated(
                    "Avro carrier of the @S0 record: its fields, for the indexed access of Avro"
                        + " paths that do not use a wrapper's custom coders.",
                    schema.getFullName()))
            .field(AvroClassParts.schemaConstant(schema))
            .field(AvroClassParts.modelField(carrier));
    AvroClassParts.conversions(schema).forEach(out::staticBlock);
    List<Schema.Field> fields = schema.getFields();
    for (Schema.Field field : fields) {
      Component.FieldBuilder slot =
          J.field(javaType(field.schema()), field.name())
              .private_()
              .initializer(initial(field.schema()));
      if (isObject(field.schema())) {
        slot.annotation(Annotation.NULLABLE);
      }
      out.field(slot.build());
    }
    var allArgs =
        J.constructor()
            .public_()
            .javadoc(GeneratedDocs.generated("A carrier holding all the record's fields."));
    for (Schema.Field field : fields) {
      allArgs.param(parameter(field));
    }
    for (Schema.Field field : fields) {
      allArgs.body(J.expr("this.@N0 = @N0", field.name()));
    }
    out.constructor(
        J.constructor()
            .public_()
            .javadoc(GeneratedDocs.generated("An empty carrier, which Avro instantiates by name."))
            .body()
            .build());
    if (!fields.isEmpty()) {
      out.constructor(allArgs.build());
    }
    AvroClassParts.accessors().forEach(out::method);

    Switch.Builder get = J.switchOn("index");
    Switch.Builder put = J.switchOn("index");
    for (Schema.Field field : fields) {
      get.caseArm(Integer.toString(field.pos()), J.expr("result = this.@N0", field.name()));
      put.caseArm(
          Integer.toString(field.pos()),
          J.expr("this.@N0 = @E1", field.name(), fromDatum(field.schema())));
    }
    Element outOfRange = J.throwing("new @T0(@S1 + index)", INDEX_OUT_OF_BOUNDS, "Invalid index: ");
    // A carrier with no fields has no index to answer: every index is out of range.
    out.method(
        J.method("get")
            .override()
            .public_()
            .returns(TypeRef.OBJECT)
            .annotation(Annotation.NULLABLE)
            .param(TypeRef.Primitive.INT, "index")
            .body(
                fields.isEmpty()
                    ? List.of(outOfRange)
                    : List.of(
                        J.local(TypeRef.OBJECT, "result", "null"),
                        get.defaultBody(outOfRange).build(),
                        J.ret("result")))
            .build(),
        J.method("put")
            .override()
            .public_()
            .param(TypeRef.Primitive.INT, "index")
            .param(TypeRef.OBJECT, "value")
            .body(fields.isEmpty() ? outOfRange : put.defaultBody(outOfRange).build())
            .build());
    JavaFile file =
        J.javaFile(
            carrier.pkg(),
            out.build(),
            Set.copyOf(AvroClassParts.conversionTypes(schema).values()));
    return AvroSources.withHeader(protoFile, SourceRenderer.render(file, formatter));
  }

  private static Param parameter(Schema.Field field) {
    TypeRef type = javaType(field.schema());
    return isObject(field.schema())
        ? J.param(type, field.name(), Annotation.NULLABLE)
        : J.param(type, field.name());
  }

  private static boolean isObject(Schema schema) {
    return switch (schema.getType()) {
      case INT, LONG, FLOAT, DOUBLE, BOOLEAN, STRING, BYTES -> false;
      default -> true;
    };
  }

  private static TypeRef javaType(Schema schema) {
    return switch (schema.getType()) {
      case INT -> TypeRef.Primitive.INT;
      case LONG -> TypeRef.Primitive.LONG;
      case FLOAT -> TypeRef.Primitive.FLOAT;
      case DOUBLE -> TypeRef.Primitive.DOUBLE;
      case BOOLEAN -> TypeRef.Primitive.BOOLEAN;
      case STRING -> CHAR_SEQUENCE;
      case BYTES -> TypeRefs.BYTE_BUFFER;
      default -> TypeRef.OBJECT;
    };
  }

  /** The value a field holds before Avro puts one: zero, empty, or null. */
  private static RawExpr initial(Schema schema) {
    return switch (schema.getType()) {
      case INT, LONG -> J.raw("0");
      case FLOAT, DOUBLE -> J.raw("0");
      case BOOLEAN -> J.raw("false");
      case STRING -> J.raw("@S0", "");
      case BYTES -> J.raw("@T0.allocate(0)", TypeRefs.BYTE_BUFFER);
      default -> J.raw("null");
    };
  }

  /** The field's value out of the datum {@code value}. */
  private static RawExpr fromDatum(Schema schema) {
    return switch (schema.getType()) {
      case INT -> J.raw("((Number) value).intValue()");
      case LONG -> J.raw("((Number) value).longValue()");
      case FLOAT -> J.raw("((Number) value).floatValue()");
      case DOUBLE -> J.raw("((Number) value).doubleValue()");
      case BOOLEAN -> J.raw("(Boolean) value");
      case STRING -> J.raw("(@T0) value", CHAR_SEQUENCE);
      case BYTES -> J.raw("(@T0) value", TypeRefs.BYTE_BUFFER);
      default -> J.raw("value");
    };
  }
}
