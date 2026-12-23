package bijnagte.recordbuf.plugin.model;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fails generation for message and enum names that cannot be a Java type where the generated code
 * needs them, instead of generating code that does not compile.
 */
public final class JavaTypeNames {

  /**
   * The {@code java.lang} types generated code uses by their simple name. A top-level type of the
   * same name hides them in its whole package.
   */
  private static final Set<String> USED_JAVA_LANG_TYPES =
      Set.of(
          "Boolean",
          "CharSequence",
          "Double",
          "Float",
          "IllegalArgumentException",
          "IllegalStateException",
          "IndexOutOfBoundsException",
          "Integer",
          "Long",
          "Number",
          "Object",
          "Override",
          "String",
          "SuppressWarnings");

  private JavaTypeNames() {}

  /** Checks the names of every type in {@code files}, which one run generates together. */
  public static void requireUsable(Collection<ProtoFile> files) {
    Map<String, String> topLevel = new HashMap<>();
    for (ProtoFile file : files) {
      for (Message message : file.messages()) {
        requireTopLevel(file, "message", message.name(), topLevel);
        requireNoBuilder(file, message);
      }
      for (Enum e : file.enums()) {
        requireTopLevel(file, "enum", e.name(), topLevel);
      }
    }
  }

  private static void requireTopLevel(
      ProtoFile file, String kind, String name, Map<String, String> seen) {
    String element = file.fileName() + ": " + kind + " " + name;
    String javaName = JavaNames.cap(name);
    if (USED_JAVA_LANG_TYPES.contains(javaName)) {
      throw new IllegalArgumentException(
          element
              + " would hide java.lang."
              + javaName
              + ", which the generated code of its package uses; rename it, or nest it in a"
              + " message");
    }
    // Also when only the case differs: the two files are one on Windows and macOS.
    String other =
        seen.putIfAbsent(file.javaPackage() + "." + javaName.toLowerCase(Locale.ROOT), element);
    if (other != null) {
      throw new IllegalArgumentException(
          element
              + " and "
              + other
              + " need the same Java source file; rename one, or give their files different"
              + " java_package options");
    }
  }

  /** A record has a nested {@code Builder}, which no type around or beside it can be named. */
  private static void requireNoBuilder(ProtoFile file, Message message) {
    requireNotBuilder(file, "message", message.name());
    for (Enum nested : message.nestedEnums()) {
      requireNotBuilder(file, "enum", message.name() + "." + nested.name());
    }
    List<Message> nested = message.nestedMessages();
    nested.forEach(n -> requireNoBuilder(file, n));
  }

  private static void requireNotBuilder(ProtoFile file, String kind, String name) {
    if (JavaNames.cap(name.substring(name.lastIndexOf('.') + 1)).equals("Builder")) {
      throw new IllegalArgumentException(
          file.fileName()
              + ": "
              + kind
              + " "
              + name
              + " clashes with the Builder of the generated record; rename it");
    }
  }
}
