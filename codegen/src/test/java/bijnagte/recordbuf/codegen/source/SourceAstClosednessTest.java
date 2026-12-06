package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Guards the closedness of the idiom set. The body is a closed set of {@link Element} nodes, each
 * one rendered statement form built through {@link J}; the set has no verbatim-line escape.
 * Widening the sealed set without a reason is a red flag, so this test pins the hierarchy to its
 * intended shape: the assertion list is updated on purpose when a statement node is added.
 */
class SourceAstClosednessTest {

  @Test
  void elementHierarchyIsTheIntendedClosedSet() {
    Set<String> permitted = simpleNames(Element.class.getPermittedSubclasses());
    assertEquals(
        new TreeSet<>(
            Arrays.asList(
                "BlankLine",
                "Break",
                "Comment",
                "ExprStatement",
                "For",
                "If",
                "LocalVar",
                "Return",
                "Switch",
                "Throw",
                // Try: decode arms catch a nested record's ConstraintViolationException and
                // re-report it under the field (Jakarta validation).
                "Try",
                "While")),
        permitted,
        "the Element idiom set must stay closed; a new node means a new rendered idiom -- "
            + "justified by a mapping need, not drift");
  }

  /**
   * Every {@code Type.*} header FQN list must be a {@code List} of {@code TypeRef}, not {@code
   * List} of {@code String}. Guards against regression to string-based FQN handling.
   */
  @Test
  void typeHeaderListsAreTypeRef() throws Exception {
    checkTypeRefList(
        Arrays.asList(RecordSpec.class, ClassSpec.class, EnumSpec.class, InterfaceSpec.class));
  }

  private static void checkTypeRefList(List<Class<?>> typeClasses) throws Exception {
    for (Class<?> tc : typeClasses) {
      for (String fieldName : Arrays.asList("extendsFqns", "implementsFqns", "permitsFqns")) {
        Field f = findField(tc, fieldName);
        if (f == null) {
          continue; // not every variant declares every list; skip absent fields
        }
        ParameterizedType pType = (ParameterizedType) f.getGenericType();
        Class<?> argType = (Class<?>) pType.getActualTypeArguments()[0];
        assertEquals(
            TypeRef.class,
            argType,
            tc.getSimpleName()
                + "#"
                + fieldName
                + " must be List<TypeRef>, found "
                + argType.getSimpleName());
      }
    }
  }

  private static @Nullable Field findField(Class<?> clazz, String name) {
    try {
      return clazz.getDeclaredField(name);
    } catch (NoSuchFieldException e) {
      return null;
    }
  }

  private static Set<String> simpleNames(Class<?>[] subtypes) {
    TreeSet<String> names = new TreeSet<>();
    for (Class<?> c : subtypes) {
      names.add(c.getSimpleName());
    }
    return names;
  }
}
