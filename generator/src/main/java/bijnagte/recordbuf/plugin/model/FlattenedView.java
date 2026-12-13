package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import io.soabase.recordbuilder.core.RecordBuilder;
import java.util.Objects;

/**
 * The view a flattened field holds, resolved by {@link Views}: what a composite needs to expose the
 * view's fields flat and to implement its view interface.
 *
 * @param view the view's message model, also when it is declared in an imported file. Its own
 *     fields carry their view facts, so a view that flattens other views is walked through it; its
 *     nested messages are as loaded. Its {@link Message#viewInterface()} is set
 * @param required whether the field is {@code not_null}, which a flattened field is unless it sets
 *     {@code (recordbuf.flatten) = {nullable: true}}: the composite's view component is non-null
 *     and the composite implements the view interface
 */
@RecordBuilder
public record FlattenedView(Message view, boolean required) {

  /**
   * @throws IllegalStateException when {@code view} has no view interface
   */
  public FlattenedView {
    if (view.viewInterface() == null) {
      throw new IllegalStateException("message " + view.type().fqn() + " is not a view");
    }
  }

  /**
   * Returns a new {@code FlattenedViewBuilder} for {@code FlattenedView}; set each component on it,
   * then call {@code build()}.
   */
  public static FlattenedViewBuilder builder() {
    return FlattenedViewBuilder.builder();
  }

  /** The view's interface type: {@code view().viewInterface()}. */
  public TypeRef.Named viewInterface() {
    return Objects.requireNonNull(view.viewInterface());
  }
}
