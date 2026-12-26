package bijnagte.recordbuf.graphql;

import graphql.schema.GraphQLObjectType;
import graphql.schema.TypeResolver;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.TypeRuntimeWiring;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The merged interface plumbing: one class-based type resolver for every interface the file wirings
 * declare. An interface is open, so the object types that implement it can come from any file, and
 * no single file's wiring can resolve it on its own.
 */
final class Interfaces {

  private Interfaces() {}

  /**
   * Registers a type resolver on {@code wiring} for each interface of {@code fileWirings}, mapping
   * a record to its object type by class over the implementing types of every file wiring.
   *
   * @throws IllegalArgumentException when two file wirings map one record class to different types
   */
  static void register(RuntimeWiring.Builder wiring, GraphQlFileWiring... fileWirings) {
    Set<String> interfaces = new LinkedHashSet<>();
    for (GraphQlFileWiring fileWiring : fileWirings) {
      interfaces.addAll(fileWiring.interfaces());
    }
    if (interfaces.isEmpty()) {
      return;
    }
    Map<Class<?>, String> typeNameByClass = merge(fileWirings);
    for (String name : interfaces) {
      wiring.type(
          TypeRuntimeWiring.newTypeWiring(name).typeResolver(resolver(name, typeNameByClass)));
    }
  }

  /** Merges the files' implementing types, failing on a record class mapped to two types. */
  static Map<Class<?>, String> merge(GraphQlFileWiring... fileWirings) {
    Map<Class<?>, String> merged = new HashMap<>();
    for (GraphQlFileWiring fileWiring : fileWirings) {
      for (Map.Entry<Class<?>, String> entry : fileWiring.interfaceImplementations().entrySet()) {
        String other = merged.putIfAbsent(entry.getKey(), entry.getValue());
        if (other != null && !other.equals(entry.getValue())) {
          throw new IllegalArgumentException(
              "record class "
                  + entry.getKey().getName()
                  + " implements interfaces as both "
                  + other
                  + " and "
                  + entry.getValue());
        }
      }
    }
    return merged;
  }

  /**
   * The object type of a value: that of its class, or for a record of a sealed message, that of the
   * message.
   */
  static @Nullable String typeName(Map<Class<?>, String> typeNameByClass, Object value) {
    String exact = typeNameByClass.get(value.getClass());
    if (exact != null) {
      return exact;
    }
    return typeNameByClass.entrySet().stream()
        .filter(entry -> entry.getKey().isInstance(value))
        .map(Map.Entry::getValue)
        .findFirst()
        .orElse(null);
  }

  /** The type resolver of interface {@code name}: the object type of the value's record class. */
  static TypeResolver resolver(String name, Map<Class<?>, String> typeNameByClass) {
    return env -> {
      Object value = Objects.requireNonNull(env.getObject(), name);
      String typeName = typeName(typeNameByClass, value);
      if (typeName == null) {
        throw new IllegalStateException(
            "no GraphQL object type implements " + name + " for " + value.getClass().getName());
      }
      return (GraphQLObjectType) env.getSchema().getType(typeName);
    };
  }
}
