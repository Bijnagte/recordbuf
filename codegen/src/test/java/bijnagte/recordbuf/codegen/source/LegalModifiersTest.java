package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Each builder exposes only the modifiers Java allows on its declaration kind. A toggle is a
 * zero-argument public method returning the builder whose name ends in {@code _}, plus {@code
 * visibility(Visibility)}; the {@code public_}, {@code protected_} and {@code private_} shortcuts
 * count as visibility. {@link Modifiers.Builder} is the shared representation behind the toggles,
 * not a declaration builder, so it is not checked.
 */
class LegalModifiersTest {

  private static final String VISIBILITY = "visibility";

  /** The legal toggles per declaration builder. */
  private static final Map<Class<?>, Set<String>> LEGAL =
      Map.of(
          ClassSpec.Builder.class, Set.of(VISIBILITY, "abstract_", "static_", "final_", "sealed_"),
          RecordSpec.Builder.class, Set.of(VISIBILITY, "static_"),
          EnumSpec.Builder.class, Set.of(VISIBILITY, "static_"),
          InterfaceSpec.Builder.class, Set.of(VISIBILITY, "static_", "sealed_"),
          Method.Builder.class, Set.of(VISIBILITY, "static_", "final_", "abstract_", "default_"),
          Constructor.Builder.class, Set.of(VISIBILITY),
          Component.FieldBuilder.class, Set.of(VISIBILITY, "static_", "final_"),
          // The builder for either a field or a component; the field set is the wider of the two.
          Component.Builder.class, Set.of(VISIBILITY, "static_", "final_"),
          Component.RecordComponentBuilder.class, Set.of());

  /** Builders of nodes that are not declarations: they have no modifiers. */
  private static final Set<Class<?>> NO_MODIFIERS =
      Set.of(
          EnumConstant.Builder.class,
          StaticBlock.Builder.class,
          LocalVar.Builder.class,
          If.Builder.class,
          While.Builder.class,
          For.Builder.class,
          Switch.Builder.class,
          SwitchExpr.Builder.class,
          Javadoc.Builder.class);

  @Test
  void each_declaration_builder_has_exactly_its_legal_toggles() {
    for (Map.Entry<Class<?>, Set<String>> entry : LEGAL.entrySet()) {
      Class<?> builder = entry.getKey();
      assertEquals(
          new TreeSet<>(entry.getValue()), toggles(builder), builder.getName() + " toggles");
      if (entry.getValue().contains(VISIBILITY)) {
        assertTrue(hasVisibilitySetter(builder), builder.getName() + " lacks visibility(..)");
      }
    }
  }

  @Test
  void other_builders_have_no_toggles() {
    for (Class<?> builder : NO_MODIFIERS) {
      assertEquals(Set.of(), toggles(builder), builder.getName() + " toggles");
    }
  }

  @Test
  void every_builder_in_the_package_is_listed() {
    Set<String> unlisted = new TreeSet<>();
    for (Class<?> type : SourcePackageClasses.all()) {
      boolean builder = type.getSimpleName().endsWith("Builder") && type != Modifiers.Builder.class;
      if (builder && !LEGAL.containsKey(type) && !NO_MODIFIERS.contains(type)) {
        unlisted.add(type.getName());
      }
    }
    assertEquals(Set.of(), unlisted, "builders missing from LEGAL or NO_MODIFIERS");
  }

  /** Covers AE3: a constructor takes no {@code static} or {@code final}. */
  @Test
  void constructor_builder_has_no_static_or_final() {
    Set<String> names = methodNames(Constructor.Builder.class);
    assertFalse(names.contains("static_"), names.toString());
    assertFalse(names.contains("final_"), names.toString());
  }

  @Test
  void record_component_builder_has_no_toggles() {
    assertEquals(Set.of(), toggles(Component.RecordComponentBuilder.class));
    assertFalse(hasVisibilitySetter(Component.RecordComponentBuilder.class));
  }

  /** The builder's toggles, with the visibility shortcuts folded into {@code visibility}. */
  private static Set<String> toggles(Class<?> builder) {
    Set<String> toggles = new TreeSet<>();
    for (var m : builder.getMethods()) {
      boolean returnsBuilder = m.getReturnType() == builder && !Modifier.isStatic(m.getModifiers());
      if (returnsBuilder && m.getParameterCount() == 0 && m.getName().endsWith("_")) {
        toggles.add(
            Set.of("public_", "protected_", "private_").contains(m.getName())
                ? VISIBILITY
                : m.getName());
      }
    }
    if (hasVisibilitySetter(builder)) {
      toggles.add(VISIBILITY);
    }
    return toggles;
  }

  private static boolean hasVisibilitySetter(Class<?> builder) {
    return Arrays.stream(builder.getMethods())
        .anyMatch(m ->
            m.getName().equals(VISIBILITY)
                && m.getReturnType() == builder
                && Arrays.equals(
                    m.getParameterTypes(), new Class<?>[] {Modifiers.Visibility.class}));
  }

  private static Set<String> methodNames(Class<?> type) {
    Set<String> names = new TreeSet<>();
    for (var m : type.getMethods()) {
      names.add(m.getName());
    }
    return names;
  }
}
