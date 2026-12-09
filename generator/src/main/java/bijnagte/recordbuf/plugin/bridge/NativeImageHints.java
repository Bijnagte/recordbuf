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
 * @param runTimeInitTargets packages (or, for a class in the default package, the class) that must
 *     be initialized at run time rather than while the image is built; sorted and distinct
 */
public record NativeImageHints(
    SortedSet<String> constructorReflectionTypes, SortedSet<String> runTimeInitTargets) {

  /** No needs. */
  public static final NativeImageHints NONE = of(Collections.emptySet(), Collections.emptySet());

  /** Defensive, sorted copies of both sets. */
  public NativeImageHints {
    constructorReflectionTypes =
        Collections.unmodifiableSortedSet(new TreeSet<>(constructorReflectionTypes));
    runTimeInitTargets = Collections.unmodifiableSortedSet(new TreeSet<>(runTimeInitTargets));
  }

  /** Hints with the given types and packages. */
  public static NativeImageHints of(
      Collection<String> constructorReflectionTypes, Collection<String> runTimeInitTargets) {
    return new NativeImageHints(
        new TreeSet<>(constructorReflectionTypes), new TreeSet<>(runTimeInitTargets));
  }

  /** The union of these hints and {@code other}. */
  public NativeImageHints merge(NativeImageHints other) {
    SortedSet<String> types = new TreeSet<>(constructorReflectionTypes);
    types.addAll(other.constructorReflectionTypes);
    SortedSet<String> packages = new TreeSet<>(runTimeInitTargets);
    packages.addAll(other.runTimeInitTargets);
    return new NativeImageHints(types, packages);
  }

  /** Whether there is nothing to register or initialize. */
  public boolean isEmpty() {
    return constructorReflectionTypes.isEmpty() && runTimeInitTargets.isEmpty();
  }
}
