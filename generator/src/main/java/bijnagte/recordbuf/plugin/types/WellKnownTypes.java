package bijnagte.recordbuf.plugin.types;

import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * The lookup over the registry of the protobuf <em>well-known types</em> (WKTs) the generator turns
 * into native Java types — the seam that lets a {@code google.protobuf.*} field resolve to a plain
 * Java / {@link bijnagte.recordbuf.runtime} type instead of its protobuf record. The registry rows
 * are the constants of {@link WellKnownType}; this class maps a type URL to its constant.
 *
 * <p>Each WKT is one of four classifications, each with its own native type and wire framing that a
 * generated codec delegates to {@link bijnagte.recordbuf.runtime.wkt.Wkt}:
 *
 * <ul>
 *   <li><b>structured</b> &mdash; carries real fields and maps to a native time/holder type: {@code
 *       Timestamp} &rarr; {@link java.time.Instant}, {@code Duration} &rarr; {@link
 *       java.time.Duration}, {@code FieldMask} &rarr; {@code bijnagte.recordbuf.runtime.FieldMask},
 *       {@code Empty} &rarr; {@code bijnagte.recordbuf.runtime.Empty}. A structured WKT is non-null
 *       with a zero default on the record.
 *   <li><b>wrapper</b> &mdash; the {@code *Value} scalar wrappers map to the boxed primitive they
 *       wrap. A wrapper is present iff the wrapper is present, so the record field is
 *       {@code @Nullable}.
 *   <li><b>bytes wrapper</b> &mdash; {@code BytesValue} maps to {@code bijnagte.recordbuf.runtime.
 *       Bytes} (the runtime already models {@code bytes} as {@code Bytes}), likewise
 *       present-iff-set.
 *   <li><b>dynamic</b> &mdash; {@code Struct}/{@code Value}/{@code ListValue}/{@code Any} carry
 *       arbitrary/unstructured shape and have <b>no canonical wire shape</b>. A reference to one
 *       fails <em>loud</em> at generation rather than being coerced; a jackson-enabled file carries
 *       it through a JSON envelope instead.
 * </ul>
 */
public final class WellKnownTypes {

  private WellKnownTypes() {}

  /** The classification of a WKT entry &mdash; how its native type and wire framing differ. */
  public enum Kind {
    /**
     * {@code Timestamp}/{@code Duration}/{@code FieldMask}/{@code Empty}: a native / runtime type.
     */
    STRUCTURED,
    /** A {@code *Value} wrapper over a boxed scalar. */
    WRAPPER,
    /** {@code BytesValue}: the runtime {@code Bytes} holder. */
    BYTES_WRAPPER,
    /** {@code Struct}/{@code Value}/{@code ListValue}/{@code Any}: no canonical wire shape. */
    DYNAMIC_UNSUPPORTED
  }

  /**
   * The Jackson node type a field of the (possibly slashed) WKT type-URL resolves to on a {@code
   * recordbuf.jackson}-enabled file &mdash; the Jackson node table. Returns {@code null} for every
   * non-dynamic WKT (those keep their native Java type) and for a value that is not a well-known
   * type.
   */
  @Nullable
  public static TypeRef nodeType(String typeUrl) {
    WellKnownType e = resolve(typeUrl);
    return (e == null) ? null : e.nodeType();
  }

  /**
   * Resolve a (possibly slashed) WKT type-URL to its registry entry. Returns {@code null} when the
   * value is not a well-known type.
   */
  @Nullable
  public static WellKnownType resolve(@Nullable String typeUrl) {
    if (typeUrl == null) {
      return null;
    }
    return REGISTRY.get(typeUrl.startsWith("/") ? typeUrl.substring(1) : typeUrl);
  }

  private static final Map<String, WellKnownType> REGISTRY = buildRegistry();

  private static Map<String, WellKnownType> buildRegistry() {
    Map<String, WellKnownType> m = new HashMap<>();
    for (WellKnownType e : WellKnownType.values()) {
      m.put(e.fqn(), e);
    }
    return Collections.unmodifiableMap(m);
  }
}
