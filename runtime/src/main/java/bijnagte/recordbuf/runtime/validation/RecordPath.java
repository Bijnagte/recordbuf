package bijnagte.recordbuf.runtime.validation;

import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * An immutable property path into a generated record, in the form a {@code Validator} reports:
 * {@code items[2].name}, {@code attributes[color]}.
 *
 * <p>As in Hibernate Validator, the index or key of a container element belongs to the node that
 * follows it: in {@code items[2].name} the {@code name} node carries index 2. A trailing index with
 * no following property (a list element itself) is carried by a node with an empty name.
 */
public final class RecordPath implements Path {

  private final List<Node> nodes;

  private RecordPath(List<Node> nodes) {
    this.nodes = nodes;
  }

  /** A path of one property node. */
  public static RecordPath property(String name) {
    return new RecordPath(List.of(new PropertyNode(name, null, null)));
  }

  /** The empty path, for a violation on the record as a whole. */
  public static RecordPath root() {
    return new RecordPath(List.of());
  }

  /**
   * This path nested under {@code property}: {@code name} under {@code owner} becomes {@code
   * owner.name}.
   */
  public RecordPath under(String property) {
    List<Node> out = new ArrayList<>(nodes.size() + 1);
    out.add(new PropertyNode(property, null, null));
    // A path keyed or indexed under no name (a map entry, which does not know its field) starts
    // with an unnamed placeholder: the property takes its place.
    boolean placeholder =
        !nodes.isEmpty() && "".equals(nodes.get(0).getName()) && !nodes.get(0).isInIterable();
    out.addAll(placeholder ? nodes.subList(1, nodes.size()) : nodes);
    return new RecordPath(Collections.unmodifiableList(out));
  }

  /**
   * This path nested under element {@code index} of the list {@code property}: {@code name} under
   * {@code items}, index 2 becomes {@code items[2].name}.
   */
  public RecordPath underIndex(String property, int index) {
    return underElement(property, index, null);
  }

  /**
   * This path nested under the entry {@code key} of the map {@code property}: {@code name} under
   * {@code attributes}, key {@code color} becomes {@code attributes[color].name}.
   */
  public RecordPath underKey(String property, Object key) {
    return underElement(property, null, key);
  }

  private RecordPath underElement(String property, @Nullable Integer index, @Nullable Object key) {
    List<Node> out = new ArrayList<>(nodes.size() + 2);
    out.add(new PropertyNode(property, null, null));
    if (nodes.isEmpty()) {
      out.add(new PropertyNode("", index, key));
    } else {
      PropertyNode first = (PropertyNode) nodes.get(0);
      out.add(new PropertyNode(first.getName(), index, key));
      out.addAll(nodes.subList(1, nodes.size()));
    }
    return new RecordPath(Collections.unmodifiableList(out));
  }

  @Override
  public Iterator<Node> iterator() {
    return nodes.iterator();
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    for (Node node : nodes) {
      if (node.isInIterable()) {
        sb.append('[');
        Object at = node.getIndex() != null ? node.getIndex() : node.getKey();
        if (at != null) {
          sb.append(at);
        }
        sb.append(']');
      }
      String name = node.getName();
      if (name != null && !name.isEmpty()) {
        if (sb.length() > 0) {
          sb.append('.');
        }
        sb.append(name);
      }
    }
    return sb.toString();
  }

  @Override
  public boolean equals(@Nullable Object o) {
    return o instanceof RecordPath other && toString().equals(other.toString());
  }

  @Override
  public int hashCode() {
    return toString().hashCode();
  }

  /** A property node; the only node kind a generated record's path contains. */
  private record PropertyNode(String name, @Nullable Integer index, @Nullable Object key)
      implements Path.PropertyNode {

    @Override
    public String getName() {
      return name;
    }

    @Override
    public boolean isInIterable() {
      return index != null || key != null;
    }

    @Override
    public @Nullable Integer getIndex() {
      return index;
    }

    @Override
    public @Nullable Object getKey() {
      return key;
    }

    @Override
    public ElementKind getKind() {
      return ElementKind.PROPERTY;
    }

    @Override
    public @Nullable Class<?> getContainerClass() {
      return null;
    }

    @Override
    public @Nullable Integer getTypeArgumentIndex() {
      return null;
    }

    @Override
    public <T extends Path.Node> T as(Class<T> nodeType) {
      if (nodeType.isInstance(this)) {
        return nodeType.cast(this);
      }
      throw new ClassCastException("a recordbuf path node is a PropertyNode, not " + nodeType);
    }

    @Override
    public String toString() {
      return name;
    }
  }
}
