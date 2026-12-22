package bijnagte.recordbuf.plugin.model;

import java.util.List;

/**
 * The Java names the view surface generates, shared by {@link Views}, which checks a composite's
 * flat names for collisions, and the writer that emits them.
 */
public final class ViewNames {

  /** The id view's method that drops the carriers. */
  public static final String TO_KEY = "toKey";

  /** The carrier accessors every record has: they are flat names of every composite. */
  public static final List<String> CARRIERS = List.of("unknownFields", "jsonExtras");

  private ViewNames() {}

  /**
   * The name of the builder's lazy sub-builder of the view {@code f} flattens, and of the private
   * method that creates it on first use.
   */
  public static String subBuilder(Field f) {
    return JavaNames.component(f.name()) + "Builder";
  }

  /** The name of the {@code to<View>()} method of {@code view}. */
  public static String toView(Message view) {
    return "to" + view.type().shortName();
  }
}
