package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Every public node type in the source package can be built through some {@link J} method, so
 * {@code J.} lists the whole DSL. A node type is a public top-level record of the package, a public
 * top-level class implementing {@link Formattable}, or a variant of {@link ArgValue}. A J method
 * reaches a type by returning it, or by returning a builder whose methods (transitively) return it.
 */
class FacadeCoverageTest {

  /** Public node types {@code J} does not build directly, each with the reason. */
  private static final Map<Class<?>, String> NOT_ON_THE_FACADE =
      Map.of(
          Modifiers.class, "the modifier set a declaration builder's toggles fill in",
          Fragment.class, "the legacy verbatim line; J.blank and J.breakLoop replace it",
          ElseIf.class, "an if clause, built by the J.ifThen builder's elseIf");

  @Test
  void every_public_node_type_is_built_by_some_facade_method() {
    Set<Class<?>> reached = reachableFromFacade();
    Set<String> missing = new TreeSet<>();
    for (Class<?> node : nodeTypes()) {
      if (!reached.contains(node) && !NOT_ON_THE_FACADE.containsKey(node)) {
        missing.add(node.getName());
      }
    }
    assertEquals(Set.of(), missing, "node types without a J factory");
  }

  @Test
  void excluded_types_are_still_node_types_the_facade_does_not_reach() {
    Set<Class<?>> reached = reachableFromFacade();
    Set<Class<?>> nodes = nodeTypes();
    for (Class<?> excluded : NOT_ON_THE_FACADE.keySet()) {
      assertTrue(nodes.contains(excluded), excluded + " is no longer a node type");
      assertTrue(!reached.contains(excluded), excluded + " is reached; drop the exclusion");
    }
  }

  @Test
  void facade_is_a_final_class_of_static_methods() {
    assertTrue(Modifier.isFinal(J.class.getModifiers()));
    assertEquals(0, J.class.getConstructors().length);
    for (Method m : J.class.getDeclaredMethods()) {
      if (Modifier.isPublic(m.getModifiers())) {
        assertTrue(Modifier.isStatic(m.getModifiers()), m.toString());
      }
    }
  }

  /** Return types of J's public methods, closed over the public methods of returned builders. */
  private static Set<Class<?>> reachableFromFacade() {
    Set<Class<?>> reached = new LinkedHashSet<>();
    Deque<Class<?>> builders = new ArrayDeque<>();
    for (Method m : J.class.getMethods()) {
      if (m.getDeclaringClass() == J.class) {
        visit(m.getReturnType(), reached, builders);
      }
    }
    while (!builders.isEmpty()) {
      for (Method m : builders.pop().getMethods()) {
        if (!Modifier.isStatic(m.getModifiers())) {
          visit(m.getReturnType(), reached, builders);
        }
      }
    }
    return reached;
  }

  private static void visit(Class<?> type, Set<Class<?>> reached, Deque<Class<?>> builders) {
    if (reached.add(type) && type.getSimpleName().endsWith("Builder")) {
      builders.push(type);
    }
  }

  /** The package's public node types. */
  private static Set<Class<?>> nodeTypes() {
    Set<Class<?>> nodes = new LinkedHashSet<>();
    for (Class<?> type : SourcePackageClasses.all()) {
      boolean topLevel = type.getEnclosingClass() == null;
      boolean isPublic = Modifier.isPublic(type.getModifiers());
      boolean formattableClass =
          !type.isInterface() && !type.isEnum() && Formattable.class.isAssignableFrom(type);
      if (topLevel && isPublic && (type.isRecord() || formattableClass)) {
        nodes.add(type);
      }
    }
    nodes.addAll(Arrays.asList(ArgValue.class.getPermittedSubclasses()));
    assertTrue(nodes.contains(LocalVar.class), "the class listing found no node types");
    return nodes;
  }
}
