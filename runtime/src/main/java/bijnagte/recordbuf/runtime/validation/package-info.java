/**
 * Field-level violations for generated records: the {@code jakarta.validation} {@link
 * jakarta.validation.ConstraintViolationException} that decode, the builder and the record
 * constructor throw when a value is missing, null, unparseable or wrongly typed.
 *
 * <p>Generated code collects violations through {@link
 * bijnagte.recordbuf.runtime.validation.ViolationCollector}, which allocates nothing until the
 * first violation and keeps at most {@link
 * bijnagte.recordbuf.runtime.validation.ViolationCollector#MAX_VIOLATIONS} of them, so valid input
 * pays nothing and hostile input stays bounded. The violations it reports look like a {@code
 * Validator}'s, so one handler can serve both decode failures and validation results.
 */
@NullMarked
package bijnagte.recordbuf.runtime.validation;

import org.jspecify.annotations.NullMarked;
