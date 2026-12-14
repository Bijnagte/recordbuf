package bijnagte.recordbuf.plugin.avro;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The named branches of the shared {@code RecordbufOneofValue} union of each Avro namespace,
 * request-wide. A document defines the wrapper from the oneofs it reaches, so two roots of one
 * namespace can need different branches, and the class is generated once per request: this index
 * unites what every document needs, in the order the documents first need it, so each of them
 * defines the wrapper the same way.
 */
final class OneofValueUnions {

  /** A named record a shared value union holds besides its primitive branches. */
  enum Branch {
    /** The well-known {@code Duration} record. */
    DURATION,
    /** The well-known {@code Empty} record. */
    EMPTY,
    /** The dynamic-well-known-type JSON envelope of the namespace. */
    ENVELOPE
  }

  private final Map<String, Set<Branch>> branchesByNamespace = new LinkedHashMap<>();

  /** An index that knows no branches yet. */
  OneofValueUnions() {}

  /** Adds {@code branches} to those {@code namespace} already needs, after them. */
  void merge(String namespace, Collection<Branch> branches) {
    branchesByNamespace
        .computeIfAbsent(namespace, ignored -> new LinkedHashSet<>())
        .addAll(branches);
  }

  /** The branches {@code namespace}'s wrapper needs, in first-needed order; empty if none. */
  Set<Branch> in(String namespace) {
    return branchesByNamespace.getOrDefault(namespace, Set.of());
  }
}
