package bijnagte.recordbuf.plugin.model;

import io.soabase.recordbuilder.core.RecordBuilder;
import org.jspecify.annotations.Nullable;

/**
 * The resolved {@code recordbuf.view_naming} option of a file: its rule for naming view interfaces.
 * A {@code null} part leaves it to the plugin parameter, then the default; an empty one means no
 * prefix or no suffix.
 *
 * @param prefix the text before the view's message name, or {@code null} when unset
 * @param suffix the text after the view's message name, or {@code null} when unset
 */
@RecordBuilder
public record ViewNaming(@Nullable String prefix, @Nullable String suffix) {
  /**
   * Returns a new {@code ViewNamingBuilder} for {@code ViewNaming}; set each component on it, then
   * call {@code build()}.
   */
  public static ViewNamingBuilder builder() {
    return ViewNamingBuilder.builder();
  }
}
