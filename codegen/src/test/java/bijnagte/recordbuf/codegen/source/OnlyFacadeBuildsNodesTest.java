package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Only {@link J} builds nodes: no public static method on another class or interface of the source
 * package returns a node, a builder or any other type of the package. {@link TypeRef} is a value
 * rather than a node, so its factories are exempt, as are the implicit methods of an enum; the
 * {@link Annotation} constants are fields, not methods. A static method on an interface is
 * implicitly public, which is why the {@link Element} and {@link ArgValue} interfaces carry none.
 * No nested {@code Builder} class has a public constructor either.
 */
class OnlyFacadeBuildsNodesTest {

  @Test
  void no_public_static_method_outside_the_facade_returns_a_node_or_builder() {
    Set<String> offenders = new TreeSet<>();
    for (Class<?> type : SourcePackageClasses.all()) {
      if (type == J.class || type.isEnum() || isTypeRef(type)) {
        continue;
      }
      for (Method m : type.getDeclaredMethods()) {
        boolean publicStatic =
            Modifier.isStatic(m.getModifiers())
                && (Modifier.isPublic(m.getModifiers()) || type.isInterface())
                && !m.isSynthetic();
        if (publicStatic && isInPackage(m.getReturnType()) && !isTypeRef(m.getReturnType())) {
          offenders.add(type.getName() + "#" + m.getName() + " -> " + m.getReturnType().getName());
        }
      }
    }
    assertEquals(Set.of(), offenders, "static factories that bypass J");
  }

  @Test
  void no_nested_builder_has_a_public_constructor() {
    Set<String> offenders = new TreeSet<>();
    int builders = 0;
    for (Class<?> type : SourcePackageClasses.all()) {
      if (type.getEnclosingClass() == null || !type.getSimpleName().endsWith("Builder")) {
        continue;
      }
      builders++;
      for (var constructor : type.getDeclaredConstructors()) {
        if (Modifier.isPublic(constructor.getModifiers())
            || Modifier.isProtected(constructor.getModifiers())) {
          offenders.add(type.getName() + " " + constructor);
        }
      }
    }
    assertTrue(builders > 0, "no nested Builder class was found; the check would pass vacuously");
    assertEquals(Set.of(), offenders, "builders a caller could construct without J");
  }

  @Test
  void the_facade_itself_has_static_factories() {
    boolean found = false;
    for (Method m : J.class.getDeclaredMethods()) {
      found |= Modifier.isPublic(m.getModifiers()) && isInPackage(m.getReturnType());
    }
    assertTrue(found, "J no longer returns package types; the check above would pass vacuously");
  }

  private static boolean isInPackage(Class<?> type) {
    Class<?> element = type;
    while (element.isArray()) {
      element = element.getComponentType();
    }
    return element.getPackageName().equals(J.class.getPackageName());
  }

  private static boolean isTypeRef(Class<?> type) {
    return TypeRef.class.isAssignableFrom(type);
  }
}
