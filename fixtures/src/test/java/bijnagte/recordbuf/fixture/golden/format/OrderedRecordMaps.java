package bijnagte.recordbuf.fixture.golden.format;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Rebuilds a recordbuf record with every map in key order, at any depth: through its components,
 * lists and nested records, and the map values.
 *
 * <p>Both Avro modes write a map in the iteration order of the value they are given, and a record's
 * maps have no defined order. A wrapper holds the record itself, so the golden formats order the
 * record's maps before wrapping it (the native path orders the converted specific record instead,
 * see {@link AvroTypes#withOrderedMaps}). Keys sort as {@link AvroTypes#compareKeys} sorts them.
 *
 * <p>A record is rebuilt through its canonical constructor, reflectively. Types of the runtime
 * library (bytes, unknown fields, well-known values) hold no maps and are returned as they are.
 */
final class OrderedRecordMaps {

  private static final String RUNTIME_PACKAGE = "bijnagte.recordbuf.runtime";

  private OrderedRecordMaps() {}

  /** Returns {@code value} with every map in key order; the argument is not modified. */
  static Object of(Object value) {
    return switch (value) {
      case null -> null;
      case Map<?, ?> map -> orderedMap(map);
      case List<?> list -> orderedList(list);
      case Record record when !record.getClass().getPackageName().startsWith(RUNTIME_PACKAGE) ->
          rebuilt(record);
      default -> value;
    };
  }

  private static Map<Object, Object> orderedMap(Map<?, ?> map) {
    List<Map.Entry<?, ?>> entries = new ArrayList<>(map.entrySet());
    entries.sort((left, right) -> AvroTypes.compareKeys(left.getKey(), right.getKey()));
    Map<Object, Object> ordered = new LinkedHashMap<>();
    for (Map.Entry<?, ?> entry : entries) {
      ordered.put(entry.getKey(), of(entry.getValue()));
    }
    return ordered;
  }

  private static List<Object> orderedList(List<?> list) {
    List<Object> ordered = new ArrayList<>(list.size());
    for (Object element : list) {
      ordered.add(of(element));
    }
    return ordered;
  }

  private static Object rebuilt(Record record) {
    RecordComponent[] components = record.getClass().getRecordComponents();
    Class<?>[] types = new Class<?>[components.length];
    Object[] arguments = new Object[components.length];
    try {
      for (int i = 0; i < components.length; i++) {
        types[i] = components[i].getType();
        Method accessor = components[i].getAccessor();
        accessor.setAccessible(true);
        arguments[i] = of(accessor.invoke(record));
      }
      Constructor<?> canonical = record.getClass().getDeclaredConstructor(types);
      canonical.setAccessible(true);
      return canonical.newInstance(arguments);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("cannot rebuild " + record.getClass().getName(), e);
    }
  }
}
