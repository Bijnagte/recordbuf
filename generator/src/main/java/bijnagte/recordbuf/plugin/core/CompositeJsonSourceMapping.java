package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.Param;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FlattenedView;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The flat Jackson surface of a composite, a message that flattens views (R16, KTD6). Every leaf of
 * its view tree is a property of the composite's own JSON object:
 *
 * <ul>
 *   <li>written through the composite's flat accessor, which carries the leaf's Jackson annotations
 *       as the view's own record has them, so a leaf writes the same text as on the view's JSON;
 *   <li>written, for a view's oneof, through a discriminator method and one getter per member (the
 *       path identity oneofs use), never an unwrapped component;
 *   <li>read by the composite's JSON creator, which takes the leaves, oneof members and
 *       discriminators as parameters and builds each view through its builder.
 * </ul>
 *
 * <p>The view components themselves are {@code JsonIgnore}d and never creator parameters. Views
 * built by the creator get no retained unknown properties: only the composite's {@code jsonExtras}
 * keeps those (R34). The views are built through their builders, so a composite reads the same
 * whatever the view's own file sets for the Jackson surface.
 */
final class CompositeJsonSourceMapping {

  private CompositeJsonSourceMapping() {}

  /**
   * The Jackson annotations a view's field {@code leaf} carries on the composite's flat accessor
   * and creator parameter: its JSON name, its aliases and its (de)serializer pair, as the view's
   * own component has them. The {@code JsonSetter} null handling of a primitive is left out: the
   * creator parameter is boxed so that a missing property leaves the view absent, and a JSON null
   * leaves the view builder's default, which is the proto3 default the null handling gives.
   */
  static List<Annotation> leafAnnotations(Field leaf, boolean micronautSerde) {
    List<Annotation> out = new ArrayList<>();
    out.add(RecordSourceMapping.jsonProperty(leaf.jsonName()));
    out.addAll(RecordSourceMapping.jsonAliases(leaf));
    out.addAll(RecordSourceMapping.temporalAnnotations(leaf, !micronautSerde));
    out.addAll(RecordSourceMapping.runtimeValueAnnotations(leaf, !micronautSerde));
    return out;
  }

  /**
   * Adds the Java names (accessors, oneof members) and JSON properties of every view {@code m}
   * flattens, transitively, so a discriminator method or property of the composite steps aside from
   * them or fails on them.
   */
  static void addFlatNames(Message m, Set<String> javaNames, Set<String> jsonNames) {
    for (Field f : m.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened != null) {
        addNames(flattened.view(), javaNames, jsonNames);
      }
    }
  }

  private static void addNames(Message view, Set<String> javaNames, Set<String> jsonNames) {
    for (Field f : view.fields()) {
      javaNames.add(f.javaName());
      FlattenedView flattened = f.flattened();
      if (flattened == null) {
        jsonNames.add(f.jsonName());
      } else {
        addNames(flattened.view(), javaNames, jsonNames);
      }
    }
    for (Oneof oneof : view.oneofs()) {
      javaNames.add(oneof.componentName());
      jsonNames.add(oneof.jsonOneof() != null ? oneof.jsonOneof() : oneof.componentName());
      for (Field member : oneof.members()) {
        javaNames.add(member.javaName());
        jsonNames.add(member.jsonName());
      }
    }
  }

  /**
   * The JSON creator's half of one flattened field: its parameters, the discriminator methods and
   * member getters of the view oneofs, the statements declaring and building the local named like
   * the field, and whether a statement passes a nullable parameter to a non-null builder setter.
   */
  record ViewRead(
      List<Param> params, List<Method> methods, List<Element> statements, boolean passesNull) {}

  /**
   * The {@link ViewRead} of the flattened field {@code f}. Its view is built when any of its
   * properties is present, nested views likewise, and is null otherwise. So a present but empty
   * nullable view, which writes no property, reads back as null: it does not survive a Jackson
   * round trip, as it does on the wire. A {@code not_null} leaf of a present view goes to the
   * view's builder even when null, and the view's constructor reports it. Discriminator method
   * names are allocated in {@code javaNames}.
   */
  static ViewRead readView(Field f, Set<String> javaNames, boolean micronautSerde) {
    ViewReader reader = new ViewReader(javaNames, micronautSerde);
    List<Element> statements = new ArrayList<>();
    reader.read(f, statements);
    return new ViewRead(reader.params, reader.methods, statements, reader.passesNull);
  }

  /** Accumulates a {@link ViewRead} over one flattened field's view tree. */
  private static final class ViewReader {
    private final Set<String> javaNames;
    private final boolean micronautSerde;
    private final List<Param> params = new ArrayList<>();
    private final List<Method> methods = new ArrayList<>();
    private boolean passesNull;

    ViewReader(Set<String> javaNames, boolean micronautSerde) {
      this.javaNames = javaNames;
      this.micronautSerde = micronautSerde;
    }

    /**
     * Adds to {@code out} the nullable local named like {@code f} and the statements building the
     * view it flattens from its parameters; returns the names of those parameters.
     */
    List<String> read(Field f, List<Element> out) {
      FlattenedView flattened = Objects.requireNonNull(f.flattened(), f.name());
      Message view = flattened.view();
      String local = f.javaName();
      // Proto names cannot contain '$', so the builder local collides with no parameter.
      String builder = local + "$";
      List<String> present = new ArrayList<>();
      List<Element> build = new ArrayList<>();
      // The unguarded set of a nullable leaf and its index in build: when that leaf is the view's
      // only property, the presence check already guards it.
      Element unguardedSet = null;
      int guardedSetIndex = -1;
      build.add(J.local(view.type().sub("Builder"), builder, "@T0.builder()", view.type()));
      for (Field leaf : view.fields()) {
        String n = leaf.javaName();
        if (leaf.flattened() != null) {
          present.addAll(read(leaf, build));
          build.add(J.expr("@N0.@N1(@N1)", builder, n));
          continue;
        }
        List<Annotation> annotations = new ArrayList<>(leafAnnotations(leaf, micronautSerde));
        annotations.add(Annotation.NULLABLE);
        params.add(J.param(TypeRefs.boxed(leaf.type()), n, annotations.toArray(new Annotation[0])));
        present.add(n);
        Element set = J.expr("@N0.@N1(@N1)", builder, n);
        if (CodecTraits.isRequired(leaf)) {
          passesNull = true;
          build.add(set);
        } else {
          unguardedSet = set;
          guardedSetIndex = build.size();
          build.add(J.ifThen("@N0 != null", n).body(set).build());
        }
      }
      for (Oneof oneof : view.oneofs()) {
        RecordSourceMapping.FlatOneofJson json =
            RecordSourceMapping.flatOneofJson(
                oneof,
                view.type(),
                J.raw("@N0()", oneof.componentName()),
                true,
                javaNames,
                micronautSerde);
        methods.addAll(json.methods());
        params.addAll(json.params());
        present.addAll(json.paramNames());
        build.add(J.expr("@N0.@N1(@E2)", builder, oneof.componentName(), json.select()));
      }
      if (present.size() == 1 && unguardedSet != null) {
        build.set(guardedSetIndex, unguardedSet);
      }
      build.add(J.expr("@N0 = @N1.build()", local, builder));
      // NullAway infers the local's nullness: an annotated local would need the type-use
      // annotation placed inside a qualified (nested) view type.
      out.add(J.local(view.type(), local, "null"));
      if (!present.isEmpty()) {
        out.add(J.ifThen(presence(present), present.toArray()).body(build).build());
      } else if (flattened.required()) {
        // A view without properties is always present when required.
        out.addAll(build);
      }
      return present;
    }

    /** {@code a != null || b != null || ...} over the {@code names} slots. */
    private static String presence(List<String> names) {
      List<String> checks = new ArrayList<>();
      for (int i = 0; i < names.size(); i++) {
        checks.add("@N" + i + " != null");
      }
      return String.join(" || ", checks);
    }
  }
}
