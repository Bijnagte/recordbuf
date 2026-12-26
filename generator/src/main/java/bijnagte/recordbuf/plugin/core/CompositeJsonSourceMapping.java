package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.Param;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FlattenedView;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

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

  /** Adds the names of {@code view}'s fields and oneofs, and of what it flattens. */
  static void addNames(Message view, Set<String> javaNames, Set<String> jsonNames) {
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
      jsonNames.add(oneof.jsonProperty());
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
   * The {@link ViewRead} of the flattened field {@code f}. A required ({@code not_null}) view is
   * always built: flat JSON cannot tell an absent required view from an empty one, so missing
   * leaves keep the view builder's defaults. A nullable view is built when any of its properties is
   * present, and is null otherwise, nested views likewise. So a present but empty nullable view,
   * which writes no property, reads back as null: it does not survive a Jackson round trip, as it
   * does on the wire. A {@code not_null} leaf of a built view goes to the view's builder even when
   * null, and the view's constructor reports it. Discriminator method names are allocated in {@code
   * javaNames}.
   */
  static ViewRead readView(
      Field f, Message composite, Set<String> javaNames, boolean micronautSerde) {
    ViewReader reader = new ViewReader(composite, javaNames, micronautSerde);
    List<Element> statements = new ArrayList<>();
    reader.read(f, statements);
    return new ViewRead(reader.params, reader.methods, statements, reader.passesNull);
  }

  /** Accumulates a {@link ViewRead} over one flattened field's view tree. */
  private static final class ViewReader {
    private final Message composite;
    private final Set<String> javaNames;
    private final boolean micronautSerde;
    private final List<Param> params = new ArrayList<>();
    private final List<Method> methods = new ArrayList<>();
    private boolean passesNull;

    ViewReader(Message composite, Set<String> javaNames, boolean micronautSerde) {
      this.composite = composite;
      this.javaNames = javaNames;
      this.micronautSerde = micronautSerde;
    }

    /**
     * Adds to {@code out} the nullable local named like {@code f} and the statements building the
     * view it flattens from its parameters; returns the checks that one of those is there.
     */
    List<RawExpr> read(Field f, List<Element> out) {
      FlattenedView flattened = Objects.requireNonNull(f.flattened(), f.name());
      Message view = flattened.view();
      String local = f.javaName();
      // Proto names cannot contain '$', so the builder local collides with no parameter.
      String builder = local + "$";
      List<RawExpr> present = new ArrayList<>();
      List<Element> build = new ArrayList<>();
      // The unguarded set of a nullable leaf and its index in build: when that leaf is a nullable
      // view's only property, the presence check already guards it.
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
        // Boxed, so a missing property leaves the view absent; a JSON null leaves the view
        // builder's default, which is the proto3 default a primitive's null handling gives.
        params.add(JacksonLeafSurface.nullableJsonParam(leaf, micronautSerde));
        present.add(J.raw("@N0 != null", n));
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
        JacksonLeafSurface.FlatOneofJson json =
            JacksonLeafSurface.flatOneofJson(
                oneof,
                view.type(),
                composite.type(),
                J.raw("@N0()", oneof.componentName()),
                true,
                SealedSourceMapping.isSealedBy(composite, oneof),
                javaNames,
                micronautSerde);
        methods.addAll(json.methods());
        params.addAll(json.params());
        present.addAll(json.present());
        build.add(J.expr("@N0.@N1(@E2)", builder, oneof.componentName(), json.select()));
      }
      if (flattened.required()) {
        // Flat JSON cannot express an absent required view, so it is always built; its own
        // not_null leaves report through its constructor.
        out.addAll(build);
        out.add(J.local(view.type(), local, "@N0.build()", builder));
        return present;
      }
      // NullAway infers the local's nullness: an annotated local would need the type-use
      // annotation placed inside a qualified (nested) view type.
      out.add(J.local(view.type(), local, "null"));
      if (!present.isEmpty()) {
        if (present.size() == 1 && unguardedSet != null) {
          build.set(guardedSetIndex, unguardedSet);
        }
        build.add(J.expr("@N0 = @N1.build()", local, builder));
        out.add(J.ifThen(anyOf(present.size()), present.toArray()).body(build).build());
      }
      return present;
    }

    /** {@code a || b || ...} over {@code count} slots. */
    private static String anyOf(int count) {
      return IntStream.range(0, count).mapToObj(i -> "@E" + i).collect(Collectors.joining(" || "));
    }
  }
}
