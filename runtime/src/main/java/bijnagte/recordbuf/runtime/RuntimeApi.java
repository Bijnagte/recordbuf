package bijnagte.recordbuf.runtime;

/**
 * The check that the runtime on the classpath is new enough for generated code. Every generated
 * codec calls {@link #require} when it is first used, so an older runtime fails with a message that
 * says what to do, not with a {@link NoSuchMethodError} somewhere in a decode.
 *
 * <p>The other direction needs no check: a newer runtime keeps running code that an older generator
 * wrote.
 */
public final class RuntimeApi {

  /**
   * The API level of this runtime. It goes up by one in a release whose generated code calls
   * something the runtime did not have before, together with the generator's own constant.
   */
  public static final int LEVEL = 1;

  private RuntimeApi() {}

  /**
   * Checks that this runtime has the API that generated code was written against.
   *
   * @param level the level the code needs
   * @throws LinkageError if this runtime is older
   */
  public static void require(int level) {
    if (level > LEVEL) {
      throw new LinkageError(
          "The recordbuf-runtime on the classpath is older than the recordbuf generator that wrote"
              + " this code (it has API level "
              + LEVEL
              + ", the code needs "
              + level
              + "). Upgrade recordbuf-runtime and the other recordbuf libraries to at least the"
              + " generator's version.");
    }
  }
}
