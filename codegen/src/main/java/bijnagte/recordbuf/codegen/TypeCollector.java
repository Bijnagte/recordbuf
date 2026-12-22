package bijnagte.recordbuf.codegen;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.codegen.source.TypeRef.Annotated;
import bijnagte.recordbuf.codegen.source.TypeRef.Array;
import bijnagte.recordbuf.codegen.source.TypeRef.Named;
import bijnagte.recordbuf.codegen.source.TypeRef.Primitive;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Resolves, for a single generated source file, the Java types it references -- and renders that
 * file's deduplicated, grouped import block.
 *
 * <p>This is a clean-room, original implementation of the import-resolution contract the plugin's
 * generated sources need; it is neither a dependency on, nor a copy of, {@code palantir/javapoet}.
 * The authoritative behavior it reproduces is the plugin's own (MIT-licensed) collector, pinned by
 * this module's {@code TypeCollectorTest}. See the plan's IP / clean-room section in {@code
 * docs/plans/2026-11-07-002-refactor-javapoet-writer-plan.md}.
 *
 * <p><b>Never imported</b> -- resolved to its bare short name and contributing no import line --
 * are {@code java.lang.*} types and types in the file's own package. Every other referenced type is
 * imported.
 *
 * <p><b>Collision:</b> a short name shared by two or more distinct fully-qualified names is emitted
 * in fully-qualified form at every reference site and contributes no import, so the consumer's
 * compiler disambiguates by the distinct fully-qualified names themselves. Two more short names
 * count as collided, because a single-type import of them would change what a short name means:
 *
 * <ul>
 *   <li>the simple name of a type the file declares ({@link #declare(TypeRef)}), the top-level type
 *       or a nested type at any depth: inside the file the declared type hides any other type with
 *       that simple name, so every other type with it is written fully qualified, including a
 *       {@code java.lang} or same-package type;
 *   <li>the simple name of a public top-level {@code java.lang} type ({@link #JAVA_LANG_TYPES}): an
 *       import of another type with that name would hide the {@code java.lang} type, which a file
 *       may use short anywhere, including in raw template text the collector cannot see, so the
 *       other type is written fully qualified and never imported.
 * </ul>
 *
 * <p><b>Nested imports:</b> a nested type the caller asks for ({@link
 * #preferNestedImport(TypeRef)}, the renderer does so for every {@code @Nullable} declaration, so
 * the annotation can stand in front of a simple name) is imported itself, {@code import
 * pkg.Outer.Inner;} (also for the file's own package, where a nested type is not in simple-name
 * scope), and written {@code Inner} at every {@link #use(TypeRef, List)} site, annotated or not.
 * The import is granted only when the simple name is free in the file: no other referenced type's
 * short form starts with it, no type the file declares has it, it is no {@code java.lang} type
 * ({@link #JAVA_LANG_TYPES}), and no other nested type asks for it. Otherwise the type resolves as
 * before ({@code Outer.Inner}, or fully qualified). A request never changes how another type
 * resolves. References rendered through a {@link ResolutionContext} (expressions, Javadoc; see
 * {@link #markRenderedThroughContext(Set)}) keep the {@code Outer.Inner} form, so the outer type's
 * import line goes only when every reference through it is a nested type imported itself and none
 * of them is rendered that way. A nested type of a type the file declares needs nothing: it is in
 * simple-name scope wherever the file uses it.
 *
 * <p><b>In-scope qualifiers:</b> a use site rendered <em>inside</em> enclosing types (a record's
 * components, a nested class's methods) passes the lexical scope chain (outermost first) to {@link
 * #use(TypeRef, List)} / {@link #resolutionContext(List)}; a qualified name whose outermost
 * enclosing type is one of those drops the leading segment, since a member type of an enclosing
 * class is in simple-name scope inside it.
 *
 * <p><b>Resolution is phased.</b> {@link #use(TypeRef)} is called once per type reference while a
 * file is emitted; because a collision depends on the whole referral set (not any single
 * reference), the set is only known once the file is walked end to end. The caller therefore emits
 * the file into a throwaway collector to gather the set, calls {@link #finalizeResolution()}, and
 * emits again. After finalization {@link #use(TypeRef)} returns collision-aware names and {@link
 * #importLines()} is final -- un-collided references are restored to their short form and the
 * behavior is idempotent.
 */
public final class TypeCollector {

  /** Fully-qualified names eligible for an import line, in first-seen order (drives grouping). */
  private final LinkedHashSet<String> importEligible = new LinkedHashSet<>();

  /**
   * Short name to the set of distinct fully-qualified names seen under it (collision detection).
   */
  private final Map<String, LinkedHashSet<String>> byShortName = new LinkedHashMap<>();

  /** Short names shared by two or more distinct fully-qualified names: never imported. */
  private final LinkedHashSet<String> collidedShortNames = new LinkedHashSet<>();

  /** The fully-qualified names of the types the file declares (see {@link #declare(TypeRef)}). */
  private final LinkedHashSet<String> declaredTypes = new LinkedHashSet<>();

  /**
   * Import line (an outer type's or a top-level type's fully-qualified name) to the fully-qualified
   * names of the referenced types that need it.
   */
  private final Map<String, Set<String>> importReferrers = new HashMap<>();

  /** The short forms' first names of references with no package (in-package or java.lang). */
  private final Set<String> bareNames = new HashSet<>();

  /** Fully-qualified name to the nested type asking to be imported itself. */
  private final Map<String, Named> nestedImportCandidates = new LinkedHashMap<>();

  /** Fully-qualified names of the references rendered through a {@link ResolutionContext}. */
  private final Set<String> renderedThroughContext = new HashSet<>();

  /**
   * Fully-qualified names of the nested types imported themselves and written by their simple name
   * at every {@link #use(TypeRef, List)} site (decided by {@link #finalizeResolution()}).
   */
  private final Set<String> nestedImports = new LinkedHashSet<>();

  /**
   * The simple names of the public top-level types of {@code java.lang} (JDK 25, plus {@code
   * Compiler}, which JDK 17 to 20 still have). A type outside {@code java.lang} with one of these
   * names is written fully qualified and never imported, since its import would hide the {@code
   * java.lang} type for the whole file.
   */
  static final Set<String> JAVA_LANG_TYPES =
      Set.of(
          "AbstractMethodError",
          "Appendable",
          "ArithmeticException",
          "ArrayIndexOutOfBoundsException",
          "ArrayStoreException",
          "AssertionError",
          "AutoCloseable",
          "Boolean",
          "BootstrapMethodError",
          "Byte",
          "CharSequence",
          "Character",
          "Class",
          "ClassCastException",
          "ClassCircularityError",
          "ClassFormatError",
          "ClassLoader",
          "ClassNotFoundException",
          "ClassValue",
          "CloneNotSupportedException",
          "Cloneable",
          "Comparable",
          "Compiler",
          "Deprecated",
          "Double",
          "Enum",
          "EnumConstantNotPresentException",
          "Error",
          "Exception",
          "ExceptionInInitializerError",
          "Float",
          "FunctionalInterface",
          "IO",
          "IllegalAccessError",
          "IllegalAccessException",
          "IllegalArgumentException",
          "IllegalCallerException",
          "IllegalMonitorStateException",
          "IllegalStateException",
          "IllegalThreadStateException",
          "IncompatibleClassChangeError",
          "IndexOutOfBoundsException",
          "InheritableThreadLocal",
          "InstantiationError",
          "InstantiationException",
          "Integer",
          "InternalError",
          "InterruptedException",
          "Iterable",
          "LayerInstantiationException",
          "LinkageError",
          "Long",
          "MatchException",
          "Math",
          "Module",
          "ModuleLayer",
          "NegativeArraySizeException",
          "NoClassDefFoundError",
          "NoSuchFieldError",
          "NoSuchFieldException",
          "NoSuchMethodError",
          "NoSuchMethodException",
          "NullPointerException",
          "Number",
          "NumberFormatException",
          "Object",
          "OutOfMemoryError",
          "Override",
          "Package",
          "Process",
          "ProcessBuilder",
          "ProcessHandle",
          "Readable",
          "Record",
          "ReflectiveOperationException",
          "Runnable",
          "Runtime",
          "RuntimeException",
          "RuntimePermission",
          "SafeVarargs",
          "ScopedValue",
          "SecurityException",
          "SecurityManager",
          "Short",
          "StableValue",
          "StackOverflowError",
          "StackTraceElement",
          "StackWalker",
          "StrictMath",
          "String",
          "StringBuffer",
          "StringBuilder",
          "StringIndexOutOfBoundsException",
          "SuppressWarnings",
          "System",
          "Thread",
          "ThreadDeath",
          "ThreadGroup",
          "ThreadLocal",
          "Throwable",
          "TypeNotPresentException",
          "UnknownError",
          "UnsatisfiedLinkError",
          "UnsupportedClassVersionError",
          "UnsupportedOperationException",
          "VerifyError",
          "VirtualMachineError",
          "Void",
          "WrongThreadException");

  private final String declaringPackage;

  /** The declaring package. */
  public String declaringPackage() {
    return declaringPackage;
  }

  private boolean frozen = false;

  /**
   * @param declaringPackage the package the collected references are being resolved within ({@code
   *     null} is treated as the empty package)
   */
  public TypeCollector(String declaringPackage) {
    this.declaringPackage = declaringPackage == null ? "" : declaringPackage;
  }

  /**
   * Records a type the file declares, the top-level type or a nested type at any depth, before
   * {@link #finalizeResolution()}. Its simple name then hides every type the file does not declare
   * whose short form starts with that name, so those render fully qualified and are not imported.
   */
  public void declare(TypeRef type) {
    declaredTypes.add(type.fqn());
  }

  /**
   * Marks the referral set complete; after this {@link #use(TypeRef)} returns collision-aware
   * names. Decides which {@link #preferNestedImport(TypeRef) nested-import requests} are granted.
   */
  public void finalizeResolution() {
    this.frozen = true;
    Set<String> claimed = new HashSet<>();
    Set<String> claimedTwice = new HashSet<>();
    for (Named candidate : nestedImportCandidates.values()) {
      if (!claimed.add(candidate.shortName())) {
        claimedTwice.add(candidate.shortName());
      }
    }
    for (Named candidate : nestedImportCandidates.values()) {
      String simpleName = candidate.shortName();
      if (!claimedTwice.contains(simpleName)
          && !declaredTypes.contains(candidate.importFqn())
          && simpleNameIsFree(simpleName)) {
        nestedImports.add(candidate.fqn());
      }
    }
  }

  /**
   * Asks, during the collect pass, for the nested type {@code type} to be imported itself and
   * written by its simple name, so a type-use annotation can stand in front of it ({@code @Nullable
   * Inner}, not {@code Outer.@Nullable Inner}). The renderer asks this for every {@code @Nullable}
   * declaration. The type is also registered as a reference. {@link #finalizeResolution()} grants
   * the request when the simple name is free in the file (see the class Javadoc) and the outer type
   * is not one the file declares; a top-level type and a type with no package are not candidates.
   */
  public void preferNestedImport(TypeRef type) {
    resolveTypeRef(type, List.of());
    if (type instanceof Named n && !n.pkg().isEmpty() && !n.enclosing().isEmpty()) {
      nestedImportCandidates.putIfAbsent(n.fqn(), n);
    }
  }

  /**
   * Records, during the collect pass, references rendered through a {@link ResolutionContext}
   * (expressions, Javadoc, annotation values, external references) rather than through {@link
   * #use(TypeRef, List)}. Those keep the {@code Outer.Inner} form of a nested type imported itself,
   * so its outer type keeps its import line.
   */
  public void markRenderedThroughContext(Set<TypeRef> refs) {
    refs.forEach(this::markRenderedThroughContext);
  }

  private void markRenderedThroughContext(TypeRef ref) {
    switch (ref) {
      case Named n -> {
        renderedThroughContext.add(n.fqn());
        n.generics().forEach(this::markRenderedThroughContext);
      }
      case Array a -> markRenderedThroughContext(a.element());
      case Primitive p -> {}
      case Annotated a -> {
        markRenderedThroughContext(a.type());
        for (Annotation annotation : a.annotations()) {
          markRenderedThroughContext(annotation.type());
          annotation
              .args()
              .forEach(arg -> arg.referencedTypes().forEach(this::markRenderedThroughContext));
        }
      }
    }
  }

  /**
   * Whether a single-type import of a nested type named {@code simpleName} changes no other name in
   * the file: no referenced type's short form starts with it (a top-level type, the outer type of a
   * nested one, or a bare name), no type the file declares has it and it is no {@code java.lang}
   * type.
   */
  private boolean simpleNameIsFree(String simpleName) {
    return !JAVA_LANG_TYPES.contains(simpleName)
        && !byShortName.containsKey(simpleName)
        && !bareNames.contains(simpleName)
        && declaredTypes.stream().noneMatch(d -> shortNameOf(d).equals(simpleName));
  }

  /**
   * Resolve a structured {@link TypeRef} to the form to emit at a use site at the top level of the
   * file (no enclosing class scope). See {@link #use(TypeRef, List)} for use sites inside classes.
   */
  public String use(TypeRef ref) {
    return use(ref, List.of());
  }

  /**
   * Scope-aware {@link #use(TypeRef)}: resolves {@code ref} for a use site rendered inside the
   * enclosing types named by {@code scope} (outermost first). During the collect pass this
   * registers the base FQN (for import-line purposes) and returns the short name; after {@link
   * #finalizeResolution()} it returns the collision-aware form. A qualified name whose outermost
   * enclosing type is one of {@code scope} renders without that leading segment — a member type of
   * an enclosing class is in simple-name scope inside it, so the qualifier is redundant (see {@link
   * Named#renderedInScope(List)}).
   */
  public String use(TypeRef ref, List<String> scope) {
    return resolveTypeRef(ref, scope);
  }

  /**
   * Resolves every {@link bijnagte.recordbuf.codegen.source.TypeRef} in the batch, registering
   * imports and updating collision state — the collect-phase entry point the renderer calls once
   * with the set aggregated from the tree's {@code referencedTypes()} results. Order within the
   * batch is irrelevant: {@link #importLines()} sorts, and collision is set-based.
   */
  public void accumulate(Set<TypeRef> refs) {
    for (TypeRef ref : refs) {
      resolveTypeRef(ref, List.of());
    }
  }

  private String resolveTypeRef(TypeRef ref, List<String> scope) {
    return switch (ref) {
      case Named n -> resolveNamed(n, scope);
      case Primitive p -> p.fqn();
      case Array a -> resolveTypeRef(a.element(), scope) + "[]";
      // Resolving the annotations' types here also registers their imports.
      case Annotated a ->
          a.annotate(
              resolveTypeRef(a.type(), scope),
              t -> resolveTypeRef(t, scope),
              e -> {
                accumulate(e.referencedTypes());
                return e.render(resolutionContext(scope));
              });
    };
  }

  private String resolveNamed(Named n, List<String> scope) {
    // Compute the resolved base (short or fully-qualified), then append generics.
    String base;
    if (n.pkg().isEmpty()) {
      bareNames.add(n.collisionKey());
      base = n.renderedInScope(scope, declaringPackage); // emitted in nesting form, no import
    } else {
      registerType(n); // register for import / collision tracking
      base = n.renderedInScope(scope, declaringPackage);
      // A collided short name is emitted fully-qualified for the out-of-package type; an in-package
      // or java.lang type occupies the short name and stays short, unless a type the file declares
      // hides it. A nested type imported itself is written by its simple name.
      if (frozen && nestedImports.contains(n.fqn())) {
        base = n.shortName();
      } else if (frozen && n.hiddenByDeclaredType(declaredTypes)) {
        base = n.fqn();
      } else if (frozen
          && collidedShortNames.contains(n.collisionKey())
          && !n.pkg().equals(declaringPackage)
          && !n.pkg().equals("java.lang")) {
        base = n.fqn(); // collided out-of-package: emit the full qualified form
      }
    }
    return base + genericsOf(n, scope);
  }

  /**
   * Registers a type as import-eligible and tracks collision by its {@link Named#collisionKey()}
   * (the outermost short name in the nesting chain). No return value — registration is a
   * side-effect consumed by {@link #importLines()} and by the frozen-state branch of {@link
   * #resolveNamed(Named, List)}. For a nested type the import target is the enclosing type's FQN
   * (Java imports {@code Outer} and references {@code Outer.Inner}); {@code java.lang.*} and
   * same-package types are deliberately excluded, so they contribute no import line.
   */
  private void registerType(Named n) {
    String importFqn = n.importFqn();
    int lastDot = importFqn.lastIndexOf('.');
    if (lastDot < 0) {
      return; // bare name -- skip
    }
    String owner = importFqn.substring(0, lastDot);
    if (owner.equals("java.lang")) {
      return; // java.lang: short, never imported, and never a collision source
    }
    String collisionKey = n.collisionKey();
    // Track every non-java.lang collision key for collision detection, including in-package types:
    // an
    // in-package type's outer short name can collide with an out-of-package type that shares it
    // (e.g.
    // the protobuf-java reference type of a recordbuf message), and that collision must be detected
    // so
    // the out-of-package type is emitted fully-qualified.
    LinkedHashSet<String> seen =
        byShortName.computeIfAbsent(collisionKey, k -> new LinkedHashSet<>());
    seen.add(importFqn);
    if (seen.size() > 1 || JAVA_LANG_TYPES.contains(collisionKey)) {
      collidedShortNames.add(collisionKey);
    }
    // Only out-of-package types contribute an import line; in-package types stay short.
    if (!owner.equals(declaringPackage)) {
      importEligible.add(importFqn);
      importReferrers.computeIfAbsent(importFqn, k -> new HashSet<>()).add(n.fqn());
    }
  }

  private String genericsOf(Named n, List<String> scope) {
    if (n.generics().isEmpty()) {
      return "";
    }
    StringBuilder sb = new StringBuilder();
    sb.append('<');
    for (int i = 0; i < n.generics().size(); i++) {
      if (i > 0) {
        sb.append(", ");
      }
      sb.append(resolveTypeRef(n.generics().get(i), scope));
    }
    sb.append('>');
    return sb.toString();
  }

  /**
   * The file's import elements, each {@code import x.y.Z;}, deduplicated and grouped: the {@code
   * java.*} package first, a single blank separator line, then every other package -- alphabetical
   * within each group. Collided names are omitted (emitted in fully-qualified form instead), the
   * nested types imported themselves are included, and an outer type only they need is omitted.
   * Empty when nothing is imported.
   */
  public List<String> importLines() {
    TreeSet<String> java = new TreeSet<>();
    TreeSet<String> other = new TreeSet<>();
    for (String fullyQualified : importEligible) {
      String shortName = shortNameOf(fullyQualified);
      Named imported =
          TypeRef.named(fullyQualified.substring(0, fullyQualified.lastIndexOf('.')), shortName);
      if (collidedShortNames.contains(shortName) || imported.hiddenByDeclaredType(declaredTypes)) {
        continue; // collided or hidden: emitted fully-qualified, so no import
      }
      if (onlyNestedImportsNeed(fullyQualified)) {
        continue; // every reference through it is a nested type imported itself
      }
      (fullyQualified.startsWith("java.") ? java : other).add(fullyQualified);
    }
    for (String fullyQualified : nestedImports) {
      (fullyQualified.startsWith("java.") ? java : other).add(fullyQualified);
    }
    List<String> lines = new ArrayList<>();
    for (String fullyQualified : java) {
      lines.add("import " + fullyQualified + ";");
    }
    if (!java.isEmpty() && !other.isEmpty()) {
      lines.add("");
    }
    for (String fullyQualified : other) {
      lines.add("import " + fullyQualified + ";");
    }
    return lines;
  }

  /**
   * Whether the import line {@code importFqn} serves only nested types imported themselves that no
   * {@link ResolutionContext} renders in their qualified form.
   */
  private boolean onlyNestedImportsNeed(String importFqn) {
    Set<String> referrers = importReferrers.getOrDefault(importFqn, Set.of());
    return !referrers.isEmpty()
        && nestedImports.containsAll(referrers)
        && referrers.stream().noneMatch(renderedThroughContext::contains);
  }

  private static String shortNameOf(String fullyQualifiedName) {
    int lastDot = fullyQualifiedName.lastIndexOf('.');
    return lastDot < 0 ? fullyQualifiedName : fullyQualifiedName.substring(lastDot + 1);
  }

  /** The post-finalization {@code ResolutionContext} for use sites at the top level of a file. */
  public ResolutionContext resolutionContext() {
    return resolutionContext(List.of());
  }

  /**
   * The post-finalization {@code ResolutionContext} for use sites rendered inside the enclosing
   * types {@code scope} (outermost first) — expression-level resolution drops in-scope enclosing
   * qualifiers (see {@link ResolutionContext#scope()}).
   */
  public ResolutionContext resolutionContext(List<String> scope) {
    return new ResolutionContext(
        declaringPackage,
        Set.copyOf(collidedShortNames),
        List.copyOf(scope),
        Set.copyOf(declaredTypes));
  }
}
