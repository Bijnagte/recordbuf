package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.ArgValue;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Constraints;
import bijnagte.recordbuf.plugin.model.ConstraintsBuilder;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldBuilder;
import bijnagte.recordbuf.plugin.model.FlattenedView;
import bijnagte.recordbuf.plugin.model.InlineMembers;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.MessageBuilder;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.OneofBuilder;
import bijnagte.recordbuf.plugin.model.SealedMessages;
import bijnagte.recordbuf.plugin.model.Sealing;
import bijnagte.recordbuf.plugin.model.Sealing.Variant;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The JSON surface of a sealed message for Micronaut Serialization ({@code micronaut_serde}).
 *
 * <p>Serde gives a creator no mapper to read a member with, so {@code Pet.fromJson} cannot work
 * there. It can choose a class by the discriminator, though, so each record gets a creator that
 * takes its own flat properties, and getters that write them. They are those of a message that
 * flattens the member as a view, which {@link #shape} makes.
 */
final class SealedSerde {

  private static final String JACKSON = "com.fasterxml.jackson.annotation.";

  /** The creator's parameter for the discriminator; no proto name has a dollar. */
  private static final String DISCRIMINATOR = "kind$";

  private SealedSerde() {}

  /** What tells Serde which record to read. */
  static List<Annotation> typeInfo(Sealing sealing) {
    TypeRef info = TypeRef.of(JACKSON + "JsonTypeInfo");
    List<ArgValue> types = new ArrayList<>();
    for (Variant variant : sealing.variants()) {
      if (variant.member() != null) {
        types.add(
            J.annotationValue(
                J.annotation(
                    TypeRef.of(JACKSON + "JsonSubTypes.Type"),
                    J.arg("value", J.classLit(variant.type())),
                    J.arg("name", variant.member().jsonName()))));
      }
    }
    return List.of(
        J.annotation(
            info,
            J.arg("use", J.constRef(TypeRef.of(JACKSON + "JsonTypeInfo.Id"), "NAME")),
            J.arg(
                "include",
                J.constRef(TypeRef.of(JACKSON + "JsonTypeInfo.As"), "EXISTING_PROPERTY")),
            J.arg("property", sealing.oneof().jsonProperty()),
            J.arg("visible", J.lit("true")),
            J.arg("defaultImpl", J.classLit(sealing.variants().getLast().type()))),
        J.annotation(
            TypeRef.of(JACKSON + "JsonSubTypes"),
            J.arg(null, J.arrayValue(types.toArray(ArgValue[]::new)))));
  }

  /**
   * The methods of a variant's record with its JSON surface: {@code methods}, the getters of its
   * flat properties annotated, and its creator.
   *
   * @param whole the record that {@code m} would have, whose methods the interface has
   */
  static List<Method> withJson(
      Message m, Sealing sealing, Variant variant, RecordSpec whole, List<Method> methods) {
    Message shape = shape(m, variant.type(), variant, sealing.oneof());
    List<Method> json = new ArrayList<>(ViewSourceMapping.viewMethods(shape, true, true));
    Method creator = null;
    for (Method method : RecordSourceMapping.jsonCreatorSurface(shape, true)) {
      if (method.name().equals("fromJson")) {
        creator = creator(m, sealing, variant, method);
      } else {
        json.add(method);
      }
    }
    json.add(discriminator(sealing, variant, whole));

    List<Method> out = new ArrayList<>(methods);
    for (Method getter : json) {
      List<Annotation> annotations =
          getter.annotations().stream().filter(SealedSourceMapping::isJson).toList();
      if (annotations.isEmpty()) {
        continue;
      }
      int own = indexOf(out, getter.name());
      if (own >= 0) {
        out.set(own, annotated(out.get(own), annotations));
      } else {
        out.add(overriding(getter, whole));
      }
    }
    out.add(Objects.requireNonNull(creator));
    return out;
  }

  private static int indexOf(List<Method> methods, String name) {
    for (int i = 0; i < methods.size(); i++) {
      if (methods.get(i).name().equals(name) && methods.get(i).params().isEmpty()) {
        return i;
      }
    }
    return -1;
  }

  private static Method annotated(Method method, List<Annotation> annotations) {
    List<Annotation> all =
        new ArrayList<>(
            method.annotations().stream().filter(a -> !SealedSourceMapping.isJson(a)).toList());
    all.addAll(annotations);
    return copy(method, all);
  }

  /** {@code getter} with {@code @Override} exactly when the interface has the method. */
  private static Method overriding(Method getter, RecordSpec whole) {
    List<Annotation> annotations = new ArrayList<>();
    boolean overrides =
        whole.methods().stream().anyMatch(method -> method.name().equals(getter.name()))
            || whole.components().stream().anyMatch(c -> c.name().equals(getter.name()));
    if (overrides) {
      annotations.add(Annotation.OVERRIDE);
    }
    getter.annotations().stream()
        .filter(a -> !a.equals(Annotation.OVERRIDE))
        .forEach(annotations::add);
    return copy(getter, annotations);
  }

  private static Method copy(Method method, List<Annotation> annotations) {
    Method.Builder out =
        J.method(method.name())
            .public_()
            .javadoc(method.javadoc())
            .annotations(annotations)
            .returns(method.returnType())
            .body(method.body());
    method.params().forEach(out::param);
    method.thrown().forEach(out::thrown);
    return out.build();
  }

  /** The getter of the discriminator, which the interface has without its JSON name. */
  private static Method discriminator(Sealing sealing, Variant variant, RecordSpec whole) {
    Annotation property = JacksonLeafSurface.jsonProperty(sealing.oneof().jsonProperty());
    String name =
        whole.methods().stream()
            .filter(method ->
                method.annotations().contains(property)
                    && method.returnType().equals(TypeRef.STRING))
            .findFirst()
            .orElseThrow()
            .name();
    Field member = variant.member();
    Method.Builder out = J.method(name).public_().annotation(property).returns(TypeRef.STRING);
    return member == null
        ? out.annotation(Annotation.NULLABLE).body(J.ret("null")).build()
        : out.body(J.ret("@S0", member.jsonName())).build();
  }

  /** The creator, which first checks the discriminator against the other properties. */
  private static Method creator(Message m, Sealing sealing, Variant variant, Method creator) {
    Field member = variant.member();
    RawExpr members = InlineJson.members(m.type(), sealing.oneof());
    List<Element> body = new ArrayList<>();
    body.add(
        member == null
            ? J.expr(
                "@T0.requireKind(@E1, null, @N2, jsonExtras)",
                TypeRefs.INLINE_ONEOF,
                members,
                DISCRIMINATOR)
            : J.expr(
                "@T0.requireKind(@E1, @S2, @N3, jsonExtras)",
                TypeRefs.INLINE_ONEOF,
                members,
                member.jsonName(),
                DISCRIMINATOR));
    body.addAll(creator.body());
    Method.Builder out =
        J.method(creator.name())
            .public_()
            .static_()
            .javadoc(creator.javadoc())
            .annotations(creator.annotations())
            .returns(creator.returnType())
            .param(
                J.param(
                    TypeRef.STRING,
                    DISCRIMINATOR,
                    JacksonLeafSurface.jsonProperty(sealing.oneof().jsonProperty()),
                    Annotation.NULLABLE))
            .body(body);
    creator.params().forEach(out::param);
    return out.build();
  }

  /**
   * The message whose record a variant looks like in JSON: {@code message} without the oneof that
   * seals it, and with the member as a required flattened field. Where {@code message} flattens the
   * view that has the oneof, the view is changed so.
   */
  private static Message shape(
      Message message, TypeRef.Named type, Variant variant, Oneof sealing) {
    Field member = variant.member();
    List<Field> fields = new ArrayList<>();
    for (Field f : message.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened == null || !has(flattened.view(), sealing)) {
        fields.add(f);
        continue;
      }
      Message view =
          shape(
              flattened.view(),
              SealedMessages.variantType(flattened.view(), member),
              variant,
              sealing);
      fields.add(
          FieldBuilder.builder(f)
              .type(view.type())
              .flattened(new FlattenedView(view, flattened.required()))
              .build());
    }
    boolean own = hasOwn(message, sealing);
    if (own && member != null) {
      fields.add(required(member, variant));
    }
    return MessageBuilder.builder(message)
        .type(type)
        .fields(fields)
        .oneofs(message.oneofs().stream().filter(o -> !o.iface().equals(sealing.iface())).toList())
        .sealed(null)
        .sealing(null)
        .build();
  }

  private static Field required(Field member, Variant variant) {
    Constraints constraints =
        member.constraints() == null
            ? Constraints.builder().notNull(true).build()
            : ConstraintsBuilder.builder(member.constraints()).notNull(true).build();
    return FieldBuilder.builder(member)
        .javaName(variant.accessor())
        .constraints(constraints)
        .flattened(flattened(variant.message()))
        .build();
  }

  /**
   * The member as a view. It may be none, so it gets a view interface, which nothing here reads.
   */
  private static @Nullable FlattenedView flattened(@Nullable Message member) {
    if (member == null) {
      return null;
    }
    return new FlattenedView(
        MessageBuilder.builder(notChosen(member))
            .viewInterface(Objects.requireNonNullElse(member.viewInterface(), member.type()))
            .build(),
        true);
  }

  /**
   * {@code member} with its sealed oneofs as ones that Serde cannot read. Serde chooses the record
   * of the outer message only, so nothing chooses that of a member that is sealed itself.
   */
  private static Message notChosen(Message member) {
    return MessageBuilder.builder(member)
        .fields(member.fields().stream().map(SealedSerde::notChosen).toList())
        .oneofs(member.oneofs().stream().map(SealedSerde::notChosen).toList())
        .build();
  }

  private static Field notChosen(Field f) {
    FlattenedView flattened = f.flattened();
    return flattened == null
        ? f
        : FieldBuilder.builder(f)
            .flattened(new FlattenedView(notChosen(flattened.view()), flattened.required()))
            .build();
  }

  private static Oneof notChosen(Oneof oneof) {
    InlineMembers inline = oneof.inline();
    return inline == null || !inline.sealed()
        ? oneof
        : OneofBuilder.builder(oneof)
            .inline(new InlineMembers(inline.properties(), false, inline.unavailable()))
            .build();
  }

  private static boolean has(Message view, Oneof sealing) {
    return hasOwn(view, sealing)
        || view.fields().stream()
            .map(Field::flattened)
            .anyMatch(inner -> inner != null && has(inner.view(), sealing));
  }

  private static boolean hasOwn(Message view, Oneof sealing) {
    return view.oneofs().stream().anyMatch(o -> o.iface().equals(sealing.iface()));
  }
}
