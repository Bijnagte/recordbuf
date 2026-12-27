package bijnagte.recordbuf.plugin.model;

import io.soabase.recordbuilder.core.RecordBuilder;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The Jakarta Bean Validation constraints a field carries, read from the {@code
 * (recordbuf.constraints)} field option, with {@code notNull} also implied by a {@code
 * (recordbuf.flatten)} without {@code nullable} and by a field the schema requires (see {@code
 * ProtoOptions#fieldConstraints}). Each component mirrors one {@code
 * jakarta.validation.constraints} annotation; {@code null} or {@code false} means the constraint is
 * not set.
 *
 * @param notNull {@code @NotNull}
 * @param notBlank {@code @NotBlank}
 * @param notEmpty {@code @NotEmpty}
 * @param sizeMin {@code @Size(min)}, or {@code null} when no lower bound is set
 * @param sizeMax {@code @Size(max)}, or {@code null} when no upper bound is set
 * @param uniqueItems {@code @UniqueItems}, which is recordbuf's own
 * @param min {@code @Min}, or {@code null}
 * @param max {@code @Max}, or {@code null}
 * @param pattern {@code @Pattern(regexp)}, or {@code null}
 * @param patternFlags {@code @Pattern(flags)}, in the order given and without repeats; never {@code
 *     null}
 * @param email {@code @Email}
 * @param positive {@code @Positive}
 * @param past {@code @Past}
 * @param future {@code @Future}
 * @param valid {@code @Valid}
 * @param items the constraints on a repeated field's elements, or {@code null}
 * @param keys the constraints on a map field's keys, or {@code null}
 * @param values the constraints on a map field's values, or {@code null}
 */
@RecordBuilder
public record Constraints(
    boolean notNull,
    boolean notBlank,
    boolean notEmpty,
    @Nullable Integer sizeMin,
    @Nullable Integer sizeMax,
    boolean uniqueItems,
    @Nullable Long min,
    @Nullable Long max,
    @Nullable String pattern,
    List<PatternFlag> patternFlags,
    boolean email,
    boolean positive,
    boolean past,
    boolean future,
    boolean valid,
    @Nullable Constraints items,
    @Nullable Constraints keys,
    @Nullable Constraints values) {
  /**
   * Returns a new {@code ConstraintsBuilder} for {@code Constraints}; set each component on it,
   * then call {@code build()}.
   */
  public static ConstraintsBuilder builder() {
    return ConstraintsBuilder.builder();
  }

  /** {@code jakarta.validation.constraints.Pattern.Flag}, one for one and in proto enum order. */
  public enum PatternFlag {
    UNIX_LINES,
    CASE_INSENSITIVE,
    COMMENTS,
    MULTILINE,
    DOTALL,
    UNICODE_CASE,
    CANON_EQ
  }

  /** Keeps {@link #patternFlags} never {@code null} and immutably owned. */
  public Constraints {
    patternFlags = patternFlags == null ? List.of() : List.copyOf(patternFlags);
  }

  /** Whether a {@code @Size} bound is set. */
  public boolean hasSize() {
    return sizeMin != null || sizeMax != null;
  }

  /** Whether any constraint is set. */
  public boolean any() {
    return notNull
        || notBlank
        || notEmpty
        || hasSize()
        || uniqueItems
        || min != null
        || max != null
        || pattern != null
        || email
        || positive
        || past
        || future
        || valid
        || items != null
        || keys != null
        || values != null;
  }
}
