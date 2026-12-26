package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.EnumConstant;
import bijnagte.recordbuf.codegen.source.EnumSpec;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Enum;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.List;

/**
 * Maps the proto {@link Enum} model into an {@link EnumSpec} of the proto-agnostic {@code source}
 * AST ({@code bijnagte.recordbuf.codegen.source}).
 *
 * <p>The spec covers the {@code public enum Name [implements ...]} header (its Javadoc and
 * {@code @Deprecated} come from the proto {@code comment} / {@code deprecated}), each constant, the
 * {@code private final int number;} field, the {@code Name(int number)} constructor, the {@code
 * getNumber()} accessor, and the reverse-lookup cluster: the {@code private static final
 * Map<Integer, Name> BY_NUMBER} field, its {@code static {}} initializer, and the {@code forNumber}
 * accessor.
 *
 * <p>The {@code Map} and {@code HashMap} types are {@link TypeRef}s, which resolve collision-aware
 * at render time.
 */
public final class EnumSourceMapping {

  private EnumSourceMapping() {}

  /**
   * Map a proto {@link Enum} model into a source-AST {@link EnumSpec}.
   *
   * @param proto the proto enum model
   * @param declaringPkg the Java package the generated enum belongs to — used to resolve the
   *     self-reference {@code Name} inside {@code Map<Integer, Name>}
   * @param jackson when {@code true} (the file has the Jackson surface) a constant with aliases
   *     carries {@code @JsonAlias} naming them; otherwise the enum stays free of Jackson
   * @param serde whether the Jackson surface has the Micronaut Serialization shape, which cannot
   *     use Jackson deserializers
   */
  public static EnumSpec toSource(Enum proto, String declaringPkg, boolean jackson, boolean serde) {
    return toSource(
        proto, TypeRef.named(declaringPkg, JavaNames.cap(proto.name())), jackson, serde);
  }

  /**
   * As {@link #toSource(Enum, String, boolean, boolean)}, for an enum nested in the record of a
   * message.
   *
   * @param selfRef the enum's own type
   */
  static EnumSpec toSource(Enum proto, TypeRef.Named selfRef, boolean jackson, boolean serde) {
    String name = selfRef.shortName();
    EnumSpec.Builder result =
        J.enumType(selfRef)
            .public_()
            .javadoc(
                GeneratedDocs.type(proto.comment(), J.doc("Enum for the @S0 proto enum.", name)));
    if (proto.deprecated()) {
      result.deprecated();
    }
    result.implement(TypeRefs.PROTOBUF_ENUM);
    if (jackson && !serde) {
      result.annotation(
          J.annotation(
              TypeRef.of("tools.jackson.databind.annotation.JsonDeserialize"),
              J.arg(
                  "using",
                  J.classLit(TypeRef.of("bijnagte.recordbuf.json.JsonEnum.Deserializer")))));
    }
    // Re-parsed from the FQN, as before: a nested interface then resolves by its qualified name.
    proto.interfaces().forEach(i -> result.implement(TypeRef.of(i.fqn())));

    // 1. The constants — each with its number ctor-arg, its own Javadoc, and its own @Deprecated.
    for (Enum.EnumConstant c : proto.constants()) {
      EnumConstant.Builder constant =
          J.enumConstant(c.name())
              .ctorArgs(J.raw("@L0", c.number()))
              .javadoc(GeneratedDocs.type(c.comment(), J.doc("Enum constant @S0.", c.name())));
      if (c.deprecated()) {
        constant.deprecated();
      }
      if (jackson && !c.aliases().isEmpty()) {
        constant.annotation(
            J.annotation(
                TypeRef.of("com.fasterxml.jackson.annotation.JsonAlias"),
                J.arg(null, c.aliases().toArray(String[]::new))));
      }
      result.enumConstant(constant.build());
    }

    // 2. The number field, constructor and accessor.
    result
        .field(J.field(TypeRef.Primitive.INT, "number").private_().final_().build())
        .constructor(
            J.constructor()
                .param(TypeRef.Primitive.INT, "number")
                .body(J.expr("this.number = number"))
                .build())
        .method(
            J.method("getNumber")
                .annotation(Annotation.OVERRIDE)
                .public_()
                .returns(TypeRef.Primitive.INT)
                .body(J.ret("number"))
                .build());

    // 3. The reverse-lookup cluster.
    TypeRef mapType = TypeRefs.MAP.withGenerics(TypeRef.INTEGER, selfRef);
    TypeRef hashMapRef = TypeRefs.HASH_MAP;

    List<Element> puts = new ArrayList<>();
    for (Enum.EnumConstant c : proto.constants()) {
      puts.add(J.expr("BY_NUMBER.put(@L0, @N1)", c.number(), c.name()));
    }

    return result
        .field(
            J.field(mapType, "BY_NUMBER")
                .private_()
                .static_()
                .final_()
                .initializer(J.raw("new @T0<>()", hashMapRef))
                .build())
        .staticBlock(J.staticBlock(puts.toArray(new Element[0])))
        .method(
            J.method("forNumber")
                .public_()
                .static_()
                .returns(selfRef)
                .param(TypeRef.Primitive.INT, "number")
                .body(J.ret("BY_NUMBER.getOrDefault(number, @N0)", firstConstantName(proto)))
                .build())
        .method(
            J.method("forNumberOrNull")
                .annotation(Annotation.NULLABLE)
                .public_()
                .static_()
                .returns(selfRef)
                .param(TypeRef.Primitive.INT, "number")
                .body(J.ret("BY_NUMBER.get(number)"))
                .build())
        .build();
  }

  /** The first constant's name, or {@code UNRECOGNIZED} when the enum has none. */
  private static String firstConstantName(Enum e) {
    return e.constants().isEmpty() ? "UNRECOGNIZED" : e.constants().get(0).name();
  }
}
