package bijnagte.recordbuf.fixture.golden.format;

import bijnagte.recordbuf.fixture.avro.AvroTrust;
import bijnagte.recordbuf.avro.wrapper.RecordWrapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.apache.avro.Conversions;
import org.apache.avro.Schema;
import org.apache.avro.data.TimeConversions;
import org.apache.avro.generic.IndexedRecord;
import org.apache.avro.specific.SpecificData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Maps a recordbuf-generated record type to its generated Avro surface: the {@code
 * <Record>AvroConverter} and the Avro specific record it converts to (native mode), or the Avro
 * wrapper around the record (wrapper mode).
 *
 * <p>The converter is generated into the record's own package and named {@code
 * <SimpleName>AvroConverter} (for {@code a.b.rec.Dyn}: {@code a.b.rec.DynAvroConverter}). The
 * specific record is not derived from a name: it is the return type of the converter's {@code
 * fromRecord}, so it holds wherever the generator puts the specific classes. When that converter
 * class does not exist, the record may still have a wrapper: the wrappers are found in the
 * native-image reflection metadata the generator writes ({@value #METADATA_ROOT}), which lists
 * every wrapper and carrier, by the parameter type of each wrapper's {@code of} factory. A record
 * with neither has no Avro surface (a message of a proto generated without Avro, an enum, a
 * map-entry record). The converter is checked first, so the native classes of the shadow run win
 * over the wrappers that sit later on its class path.
 *
 * <p>Avro's {@link ClassSecurityValidator} refuses to read or write a specific class it does not
 * trust, and the existing tests each install their own global validator for the classes they use.
 * {@link Binding#ensureTrusted} replaces that per-class setup: it adds every class a specific
 * record's schema reaches to the global validator, but only the ones the current validator does not
 * already trust, so it neither undoes nor is undone by a validator another test installed.
 *
 * <p>Both modes write a map in the iteration order of the value they were given, and a record's
 * maps have no defined order (a {@code HashMap}, or a {@code Map.of} whose order changes from run
 * to run). {@link Binding#fromRecordWithOrderedMaps} puts every map into key order first: the
 * wrapper's record is rebuilt with ordered maps ({@link OrderedRecordMaps}), the native specific
 * record is reordered after the converter ({@link #withOrderedMaps}).
 */
final class AvroTypes {

  private static final String CONVERTER_SUFFIX = "AvroConverter";
  private static final String METADATA_ROOT = "META-INF/native-image/recordbuf-generated";
  private static final String METADATA_FILE = "reachability-metadata.json";
  private static final String MAP_ENTRY_SUFFIX = "EntryAvro";

  /** The wrapper index of one class loader: built once, from the native-image metadata. */
  private static final Map<ClassLoader, Map<Class<?>, Class<?>>> WRAPPERS =
      new ConcurrentHashMap<>();

  /**
   * The model the harness reads and writes SpecificCompiler classes with: the logical types of the
   * bridge converted, as each class's own model does. Avro's global model has these conversions
   * only from 1.12.2 on.
   */
  private static final SpecificData NATIVE_MODEL = nativeModel();

  private AvroTypes() {}

  private static SpecificData nativeModel() {
    SpecificData model = new SpecificData(AvroTypes.class.getClassLoader());
    model.addLogicalTypeConversion(new TimeConversions.TimestampMicrosConversion());
    model.addLogicalTypeConversion(new TimeConversions.LocalTimestampMicrosConversion());
    model.addLogicalTypeConversion(new TimeConversions.DateConversion());
    model.addLogicalTypeConversion(new TimeConversions.TimeMicrosConversion());
    model.addLogicalTypeConversion(new Conversions.UUIDConversion());
    return model;
  }

  /** The generated Avro surface of one record type: a converter pair, or a wrapper. */
  static final class Binding {

    private final Class<?> specificType;
    private final Method toRecord;
    private final Method fromRecord;
    private final boolean wrapper;

    private Binding(Class<?> specificType, Method toRecord, Method fromRecord, boolean wrapper) {
      this.specificType = specificType;
      this.toRecord = toRecord;
      this.fromRecord = fromRecord;
      this.wrapper = wrapper;
    }

    /** Returns the Avro specific record class the record converts to or is wrapped in. */
    Class<?> specificType() {
      return specificType;
    }

    /** Returns whether the specific record is a wrapper, not a SpecificCompiler class. */
    boolean isWrapper() {
      return wrapper;
    }

    /**
     * Converts a recordbuf record to its Avro specific record: through the generated converter, or
     * by wrapping it.
     */
    Object fromRecord(Object record) throws Exception {
      return invoke(fromRecord, record);
    }

    /**
     * Converts a recordbuf record to its Avro specific record like {@link #fromRecord} with every
     * map in key order (see {@link AvroTypes}). The argument is not touched. This is what the
     * golden formats encode.
     */
    Object fromRecordWithOrderedMaps(Object record) throws Exception {
      if (wrapper) {
        return fromRecord(OrderedRecordMaps.of(record));
      }
      return withOrderedMaps(schema(), fromRecord(record));
    }

    /** Converts an Avro specific record to its recordbuf record. */
    Object toRecord(Object specific) throws Exception {
      return wrapper ? ((RecordWrapper<?, ?>) specific).record() : invoke(toRecord, specific);
    }

    /** The model of {@link AvroPath#INDEXED}: field by field, with no custom coders. */
    SpecificData indexedModel() {
      return wrapper ? SpecificData.get() : NATIVE_MODEL;
    }

    /** Returns the schema of the specific record. */
    Schema schema() throws ReflectiveOperationException {
      return (Schema) specificType.getMethod("getClassSchema").invoke(null);
    }

    /**
     * Makes sure Avro trusts the specific record class and every named class its schema reaches (nested records, enums, fixed types).
     */
    void ensureTrusted() throws ReflectiveOperationException {
      List<Class<?>> reached = new ArrayList<>();
      collectNamedClasses(
          schema(), specificType.getClassLoader(), reached, new IdentityHashMap<>());
      AvroTrust.trust(reached.stream().map(Class::getName).toArray(String[]::new));
    }
  }

  /**
   * Returns the Avro surface of {@code recordType}, or empty if it has neither a generated
   * converter nor a wrapper.
   */
  static Optional<Binding> bindingFor(Class<?> recordType) {
    Class<?> converter;
    try {
      converter =
          Class.forName(
              recordType.getPackageName() + "." + recordType.getSimpleName() + CONVERTER_SUFFIX,
              false,
              recordType.getClassLoader());
    } catch (ClassNotFoundException e) {
      return wrapperBinding(recordType);
    }
    try {
      Method fromRecord = converter.getMethod("fromRecord", recordType);
      Class<?> specificType = fromRecord.getReturnType();
      Method toRecord = converter.getMethod("toRecord", specificType);
      return Optional.of(new Binding(specificType, toRecord, fromRecord, false));
    } catch (NoSuchMethodException e) {
      throw new IllegalStateException(
          converter.getName() + " lacks the fromRecord/toRecord pair for " + recordType.getName(),
          e);
    }
  }

  private static Optional<Binding> wrapperBinding(Class<?> recordType) {
    Class<?> wrapperType = wrappersByRecord(recordType.getClassLoader()).get(recordType);
    if (wrapperType == null) {
      return Optional.empty();
    }
    try {
      return Optional.of(
          new Binding(wrapperType, null, wrapperType.getMethod("of", recordType), true));
    } catch (NoSuchMethodException e) {
      throw new IllegalStateException(wrapperType.getName() + " lacks of(" + recordType + ")", e);
    }
  }

  /**
   * Returns every wrapper class of the class path, by the record type its {@code of} factory takes.
   * The metadata lists each wrapper and carrier by name; a class with a static one-argument {@code
   * of} that returns a {@link RecordWrapper} is a wrapper. A class a metadata file lists twice (the
   * same resource under two class path roots) is indexed once, and a native class (no {@code of})
   * is not a wrapper.
   */
  static Map<Class<?>, Class<?>> wrappersByRecord(ClassLoader loader) {
    return WRAPPERS.computeIfAbsent(loader, AvroTypes::indexWrappers);
  }

  private static Map<Class<?>, Class<?>> indexWrappers(ClassLoader loader) {
    JsonMapper json = new JsonMapper();
    Map<Class<?>, Class<?>> index = new LinkedHashMap<>();
    try {
      Enumeration<URL> roots = loader.getResources(METADATA_ROOT);
      while (roots.hasMoreElements()) {
        Path root = Path.of(roots.nextElement().toURI());
        try (Stream<Path> files = Files.walk(root)) {
          for (Path file : files.filter(AvroTypes::isMetadataFile).sorted().toList()) {
            for (JsonNode entry : json.readTree(file.toFile()).get("reflection")) {
              addWrapper(index, entry.get("type").asString(), loader);
            }
          }
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
    return Map.copyOf(index);
  }

  private static boolean isMetadataFile(Path file) {
    return Files.isRegularFile(file) && file.getFileName().toString().equals(METADATA_FILE);
  }

  private static void addWrapper(Map<Class<?>, Class<?>> index, String name, ClassLoader loader) {
    Class<?> type;
    try {
      type = Class.forName(name, false, loader);
    } catch (ClassNotFoundException e) {
      return;
    }
    if (!RecordWrapper.class.isAssignableFrom(type)) {
      return;
    }
    for (Method method : type.getMethods()) {
      if (method.getName().equals("of")
          && Modifier.isStatic(method.getModifiers())
          && method.getParameterCount() == 1
          && method.getReturnType() == type) {
        index.putIfAbsent(method.getParameterTypes()[0], type);
      }
    }
  }

  /** Returns why {@code recordType} has no Avro surface, or empty if it has one. */
  static Optional<String> missingReason(Class<?> recordType) {
    if (bindingFor(recordType).isPresent()) {
      return Optional.empty();
    }
    return Optional.of(
        "no generated "
            + recordType.getPackageName()
            + "."
            + recordType.getSimpleName()
            + CONVERTER_SUFFIX
            + " or Avro wrapper exists for "
            + recordType.getName()
            + " (generated without Avro, or not a message)");
  }

  /** Returns the binding of {@code recordType}, or fails naming the missing converter. */
  static Binding requireBinding(Class<?> recordType) {
    return bindingFor(recordType)
        .orElseThrow(() ->
            new IllegalArgumentException(missingReason(recordType).orElse(recordType.getName())));
  }

  /**
   * Returns a copy of {@code datum} (a value of {@code schema}) in which every map is replaced by a
   * {@link LinkedHashMap} in key order, at any depth: under records, array elements, union branches
   * and other maps. Keys are Avro strings (Utf8 or String) and sort by their string value. The
   * argument is not modified.
   *
   * <p>A proto map whose key is not a string has no Avro map. The generator writes it as an array
   * of {@code <Field>EntryAvro} records ({@code key}, {@code value}); such an array, recognized by
   * that name and shape on the field that holds it, is sorted by key too (numbers numerically,
   * booleans false before true).
   */
  static Object withOrderedMaps(Schema schema, Object datum) {
    return orderMaps(schema, NATIVE_MODEL.deepCopy(schema, datum), null);
  }

  /**
   * Orders the maps of {@code value} in place where it is a record, otherwise returns a new one.
   */
  private static Object orderMaps(Schema schema, Object value, String holdingFieldName) {
    if (value == null) {
      return null;
    }
    return switch (schema.getType()) {
      case RECORD -> {
        IndexedRecord record = (IndexedRecord) value;
        for (Schema.Field field : schema.getFields()) {
          record.put(field.pos(), orderMaps(field.schema(), record.get(field.pos()), field.name()));
        }
        yield record;
      }
      case ARRAY -> {
        List<Object> ordered = new ArrayList<>();
        for (Object element : (List<?>) value) {
          ordered.add(orderMaps(schema.getElementType(), element, null));
        }
        if (isMapEntryArray(schema, holdingFieldName)) {
          ordered.sort(
              Comparator.comparing(
                  entry -> ((IndexedRecord) entry).get(0), AvroTypes::compareKeys));
        }
        yield ordered;
      }
      case MAP -> {
        Map<?, ?> map = (Map<?, ?>) value;
        List<Map.Entry<?, ?>> entries = new ArrayList<>(map.entrySet());
        entries.sort(Comparator.comparing(entry -> entry.getKey().toString()));
        Map<CharSequence, Object> ordered = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : entries) {
          ordered.put(
              (CharSequence) entry.getKey(),
              orderMaps(schema.getValueType(), entry.getValue(), null));
        }
        yield ordered;
      }
      case UNION ->
          orderMaps(
              schema.getTypes().get(NATIVE_MODEL.resolveUnion(schema, value)),
              value,
              holdingFieldName);
      default -> value;
    };
  }

  private static boolean isMapEntryArray(Schema arraySchema, String holdingFieldName) {
    Schema element = arraySchema.getElementType();
    if (holdingFieldName == null
        || element.getType() != Schema.Type.RECORD
        || element.getFields().size() != 2) {
      return false;
    }
    String entryName =
        Character.toUpperCase(holdingFieldName.charAt(0))
            + holdingFieldName.substring(1)
            + MAP_ENTRY_SUFFIX;
    return element.getName().equals(entryName)
        && element.getFields().get(0).name().equals("key")
        && element.getFields().get(1).name().equals("value");
  }

  /** Orders map keys: numbers numerically, booleans false before true, the rest by text. */
  static int compareKeys(Object left, Object right) {
    return switch (left) {
      case Integer l -> Integer.compare(l, (Integer) right);
      case Long l -> Long.compare(l, (Long) right);
      case Boolean l -> Boolean.compare(l, (Boolean) right);
      default -> left.toString().compareTo(right.toString());
    };
  }

  private static void collectNamedClasses(
      Schema schema,
      ClassLoader loader,
      List<Class<?>> out,
      IdentityHashMap<Schema, Boolean> seen) {
    switch (schema.getType()) {
      case RECORD -> {
        if (seen.put(schema, Boolean.TRUE) != null) {
          return;
        }
        addNamedClass(schema, loader, out);
        for (Schema.Field field : schema.getFields()) {
          collectNamedClasses(field.schema(), loader, out, seen);
        }
      }
      case ENUM, FIXED -> addNamedClass(schema, loader, out);
      case ARRAY -> collectNamedClasses(schema.getElementType(), loader, out, seen);
      case MAP -> collectNamedClasses(schema.getValueType(), loader, out, seen);
      case UNION -> {
        for (Schema branch : schema.getTypes()) {
          collectNamedClasses(branch, loader, out, seen);
        }
      }
      default -> {}
    }
  }

  private static void addNamedClass(Schema schema, ClassLoader loader, List<Class<?>> out) {
    try {
      out.add(Class.forName(schema.getFullName(), false, loader));
    } catch (ClassNotFoundException e) {
      // a schema type with no compiled class is read generically; there is nothing to trust
    }
  }

  private static Object invoke(Method method, Object argument) throws Exception {
    try {
      return method.invoke(null, argument);
    } catch (InvocationTargetException e) {
      if (e.getCause() instanceof Exception cause) {
        throw cause;
      }
      throw e;
    }
  }
}
