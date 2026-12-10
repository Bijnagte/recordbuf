package bijnagte.recordbuf.plugin.model;

import io.soabase.recordbuilder.core.RecordBuilder;
import org.jspecify.annotations.Nullable;

/**
 * The resolved {@code recordbuf.view} option of a message: it is a view, a message other messages
 * can flatten.
 *
 * @param name the explicit simple name of the view interface, which overrides every naming rule, or
 *     {@code null} when the option leaves it to the rules
 */
@RecordBuilder
public record ViewDeclaration(@Nullable String name) {
  /**
   * Returns a new {@code ViewDeclarationBuilder} for {@code ViewDeclaration}; set each component on
   * it, then call {@code build()}.
   */
  public static ViewDeclarationBuilder builder() {
    return ViewDeclarationBuilder.builder();
  }
}
