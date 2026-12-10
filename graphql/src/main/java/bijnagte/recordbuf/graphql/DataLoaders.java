package bijnagte.recordbuf.graphql;

import org.dataloader.DataLoaderFactory;
import org.dataloader.DataLoaderRegistry;
import org.dataloader.MappedBatchLoader;

/**
 * Registration of the batch loaders that edges and entity lookups read through. A loader is looked
 * up by the referenced record's class name ({@link Class#getName()}), which is the default name
 * Spring for GraphQL's {@code BatchLoaderRegistry.forTypePair} uses, so a Spring app needs no
 * recordbuf glue. This helper is for plain graphql-java.
 *
 * <p>An edge whose {@code recordbuf.ref} names a key other than the target's default key (its
 * entity key, else {@code id}) reads a loader that batches by that key instead, named {@code <class
 * name>#<proto key field name>}. Spring apps register it with {@code
 * BatchLoaderRegistry.forName(DataLoaders.name(type, keyField))}.
 *
 * <p>A record keyed by an id view (an entity whose key flattens a view, and the refs that hold that
 * view) is loaded under the same name, and its loader's keys are id view records. Generated edges
 * and entity lookups pass each id through the view's {@code toKey()} first, which drops its unknown
 * fields and JSON extras, so a key decoded with either still equals the key the loader maps.
 */
public final class DataLoaders {

  private DataLoaders() {}

  /**
   * Returns the name a batch loader for {@code type} is registered under.
   *
   * @param type the referenced record class
   * @return {@code type.getName()}
   */
  public static String name(Class<?> type) {
    return type.getName();
  }

  /**
   * Returns the name a batch loader for {@code type} keyed by {@code keyField} is registered under:
   * the loader an edge reads when its {@code recordbuf.ref} overrides the target's default key.
   *
   * @param type the referenced record class
   * @param keyField the proto name of the key field the loader's ids match
   * @return {@code type.getName() + "#" + keyField}
   */
  public static String name(Class<?> type, String keyField) {
    return type.getName() + "#" + keyField;
  }

  /**
   * Registers a batch loader for {@code type} under {@link #name(Class)}. The loader maps a set of
   * ids to the records found for them; an id it leaves out resolves to a missing record.
   *
   * @param registry the registry the request's {@code ExecutionInput} carries
   * @param type the record class the loader loads
   * @param loader the batch loader: a set of ids to the found records, keyed by id
   * @param <K> the id type
   * @param <T> the record type
   * @return {@code registry}, for chaining
   */
  public static <K, T> DataLoaderRegistry register(
      DataLoaderRegistry registry, Class<T> type, MappedBatchLoader<K, T> loader) {
    return registry.register(name(type), DataLoaderFactory.newMappedDataLoader(loader));
  }

  /**
   * Registers a batch loader for {@code type} under {@link #name(Class, String)}: the loader of the
   * edges whose {@code recordbuf.ref} names {@code keyField} as the target's key.
   *
   * @param registry the registry the request's {@code ExecutionInput} carries
   * @param type the record class the loader loads
   * @param keyField the proto name of the key field the loader's ids match
   * @param loader the batch loader: a set of key values to the found records, keyed by key value
   * @param <K> the key type
   * @param <T> the record type
   * @return {@code registry}, for chaining
   */
  public static <K, T> DataLoaderRegistry register(
      DataLoaderRegistry registry, Class<T> type, String keyField, MappedBatchLoader<K, T> loader) {
    return registry.register(name(type, keyField), DataLoaderFactory.newMappedDataLoader(loader));
  }
}
