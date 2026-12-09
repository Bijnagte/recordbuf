package bijnagte.recordbuf.plugin.bridge;

import java.util.Collection;
import java.util.Collections;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * What the output of a {@link FormatBridge} needs from a GraalVM native image, beyond the records
 * the generator always emits.
 *
 * @param constructorReflectionTypes binary names of generated classes that a library instantiates
 *     by name, so their constructors must be registered for reflection; sorted and distinct
 * @param runTimeInitClasses fully qualified names of the classes that must be initialized at run
 *     time rather than while the image is built; sorted and distinct. Classes, not packages:
 *     native-image's package form also covers every subpackage and every other class in the package
 */
public record NativeImageHints(
    SortedSet<String> constructorReflectionTypes, SortedSet<String> runTimeInitClasses) {

  /** No needs. */
  public static final NativeImageHints NONE = of(Collections.emptySet(), Collections.emptySet());

  /** Defensive, sorted copies of both sets. */
  public NativeImageHints {
    constructorReflectionTypes =
        Collections.unmodifiableSortedSet(new TreeSet<>(constructorReflectionTypes));
    runTimeInitClasses = Collections.unmodifiableSortedSet(new TreeSet<>(runTimeInitClasses));
  }

  /** Hints with the given reflection types and run-time-initialized classes. */
  public static NativeImageHints of(
      Collection<String> constructorReflectionTypes, Collection<String> runTimeInitClasses) {
    return new NativeImageHints(
        new TreeSet<>(constructorReflectionTypes), new TreeSet<>(runTimeInitClasses));
  }

  /** The union of these hints and {@code other}. */
  public NativeImageHints merge(NativeImageHints other) {
    SortedSet<String> types = new TreeSet<>(constructorReflectionTypes);
    types.addAll(other.constructorReflectionTypes);
    SortedSet<String> initClasses = new TreeSet<>(runTimeInitClasses);
    initClasses.addAll(other.runTimeInitClasses);
    return new NativeImageHints(types, initClasses);
  }

  /** Whether there is nothing to register or initialize. */
  public boolean isEmpty() {
    return constructorReflectionTypes.isEmpty() && runTimeInitClasses.isEmpty();
  }
}
