package bijnagte.recordbuf.graphql;

import graphql.schema.DataFetchingEnvironment;
import org.jspecify.annotations.Nullable;

/**
 * Non-null access to the source object of a data fetcher, for generated fetchers. graphql-java
 * declares {@link DataFetchingEnvironment#getSource()} nullable (the root fetcher has no source),
 * but a field fetcher on an object type always has one.
 */
public final class Sources {

  private Sources() {}

  /**
   * Returns the environment's source object as {@code type}.
   *
   * @param env the fetcher's environment
   * @param type the record class the fetcher is registered on
   * @param <T> the source type
   * @return the source, never {@code null}
   * @throws IllegalStateException when the environment has no source
   * @throws ClassCastException when the source is not an instance of {@code type}
   */
  public static <T> T source(DataFetchingEnvironment env, Class<T> type) {
    @Nullable Object source = env.getSource();
    if (source == null) {
      throw new IllegalStateException(
          "no source object for field " + env.getExecutionStepInfo().getPath());
    }
    return type.cast(source);
  }
}
