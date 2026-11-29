package bijnagte.recordbuf.graphql;

import org.dataloader.DataLoaderFactory;
import org.dataloader.DataLoaderRegistry;
import org.dataloader.MappedBatchLoader;

/**
 * Registration of the batch loaders that edges and entity lookups read through. A loader is looked
 * up by the referenced record's class name ({@link Class#getName()}), which is the default name
 * Spring for GraphQL's {@code BatchLoaderRegistry.forTypePair} uses, so a Spring app needs no
 * recordbuf glue. This helper is for plain graphql-java.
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
}
