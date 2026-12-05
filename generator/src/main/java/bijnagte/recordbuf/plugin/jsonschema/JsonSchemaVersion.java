package bijnagte.recordbuf.plugin.jsonschema;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * The JSON Schema spec versions the bridge can emit. Each constant owns the value it writes as
 * {@code $schema}; a version is added here, with whatever keyword differences it brings in the
 * generator, and the {@code latest} alias follows the last constant.
 */
public enum JsonSchemaVersion {
  /** JSON Schema 2020-12. */
  V2020_12("2020-12", "https://json-schema.org/draft/2020-12/schema");

  /** The alias that selects the newest supported version. */
  public static final String LATEST = "latest";

  private final String label;
  private final String schemaUri;

  JsonSchemaVersion(String label, String schemaUri) {
    this.label = label;
    this.schemaUri = schemaUri;
  }

  /** The value users pass as {@code jsonschema_version}, such as {@code 2020-12}. */
  public String label() {
    return label;
  }

  /** The metaschema URI written as {@code $schema}. */
  public String schemaUri() {
    return schemaUri;
  }

  /** The newest supported version. */
  public static JsonSchemaVersion latest() {
    JsonSchemaVersion[] all = values();
    return all[all.length - 1];
  }

  /**
   * Resolve a {@code jsonschema_version} value: {@code null}, blank and {@code latest} give the
   * newest version; anything else must be a version label.
   *
   * @throws IllegalStateException listing the supported values when {@code value} is unknown
   */
  public static JsonSchemaVersion parse(@Nullable String value) {
    if (value == null || value.isBlank()) {
      return latest();
    }
    String v = value.trim().toLowerCase(Locale.ROOT);
    if (v.equals(LATEST)) {
      return latest();
    }
    for (JsonSchemaVersion version : values()) {
      if (version.label.equals(v)) {
        return version;
      }
    }
    throw new IllegalStateException(
        "jsonschema_version \""
            + value
            + "\" is not supported; use one of: "
            + Arrays.stream(values())
                .map(JsonSchemaVersion::label)
                .collect(Collectors.joining(", "))
            + ", "
            + LATEST);
  }
}
