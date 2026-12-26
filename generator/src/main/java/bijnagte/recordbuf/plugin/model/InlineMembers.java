package bijnagte.recordbuf.plugin.model;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * The members of a oneof whose fields are beside the discriminator in JSON ({@code
 * recordbuf.json_oneof_style}).
 *
 * @param properties by the proto name of the member, the JSON names of its fields and their aliases
 * @param sealed whether the oneof seals the message of the JSON object. Its records can then be
 *     read without the mapper, by their discriminator
 * @param unavailable why this JSON cannot be made although the option asks for it, as the end of a
 *     sentence, or {@code null}
 */
public record InlineMembers(
    Map<String, List<String>> properties, boolean sealed, @Nullable String unavailable) {}
