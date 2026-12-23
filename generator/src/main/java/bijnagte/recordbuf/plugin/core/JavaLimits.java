package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.Constructor;
import bijnagte.recordbuf.codegen.source.EnumSpec;
import bijnagte.recordbuf.codegen.source.InterfaceSpec;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.Param;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.Type;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.List;
import java.util.stream.Stream;

/**
 * The size limits of a class file that a large message or enum can pass. javac reports them on the
 * generated code, far from the cause, so generation fails first and names the message.
 */
final class JavaLimits {

  /** The parameter slots of a method (JVMS 4.3.3); a {@code long} or {@code double} takes two. */
  private static final int MAX_SLOTS = 255;

  /**
   * The constants whose creation and lookup entry fit in the 64 KiB of the enum's static
   * initializer, at up to 37 bytes each.
   */
  private static final int MAX_ENUM_CONSTANTS = 1_770;

  private JavaLimits() {}

  /** Fails when {@code type}, or a type nested in it, is too large for a class file. */
  static void check(String protoFile, Type type) {
    switch (type) {
      case RecordSpec r -> {
        checkSlots(protoFile, r.name(), 1 + slots(r.components().stream().map(Component::type)));
        checkMembers(protoFile, r.name(), r.constructors(), r.methods());
      }
      case ClassSpec c -> checkMembers(protoFile, c.name(), c.constructors(), c.methods());
      case EnumSpec e -> {
        int constants = e.enumConstants().size();
        if (constants > MAX_ENUM_CONSTANTS) {
          throw new IllegalArgumentException(
              protoFile
                  + ": enum "
                  + e.name().shortName()
                  + " has "
                  + constants
                  + " values, more than fit in a Java enum (at most "
                  + MAX_ENUM_CONSTANTS
                  + "); use an integer field instead");
        }
        checkMembers(protoFile, e.name(), e.constructors(), e.methods());
      }
      case InterfaceSpec i -> checkMembers(protoFile, i.name(), List.of(), i.methods());
    }
    type.nested().forEach(nested -> check(protoFile, nested));
  }

  private static void checkMembers(
      String protoFile, TypeRef owner, List<Constructor> constructors, List<Method> methods) {
    for (Constructor c : constructors) {
      checkSlots(protoFile, owner, 1 + slots(c.params().stream().map(Param::type)));
    }
    for (Method m : methods) {
      // One slot too many for a static method, which has no receiver: not worth telling apart.
      checkSlots(protoFile, owner, 1 + slots(m.params().stream().map(Param::type)));
    }
  }

  private static int slots(Stream<TypeRef> types) {
    return types.mapToInt(JavaLimits::slots).sum();
  }

  private static int slots(TypeRef type) {
    return switch (type) {
      case TypeRef.Annotated a -> slots(a.type());
      case TypeRef.Primitive p when p.fqn().equals("long") || p.fqn().equals("double") -> 2;
      default -> 1;
    };
  }

  private static void checkSlots(String protoFile, TypeRef owner, int slots) {
    if (slots > MAX_SLOTS) {
      throw new IllegalArgumentException(
          protoFile
              + ": message "
              + owner.shortName()
              + " has too many fields for a Java record. A Java method takes at most "
              + MAX_SLOTS
              + " parameters, of which a long or double counts twice, and this one needs "
              + slots
              + " (every oneof member counts too); move some of the fields to a message of their"
              + " own");
    }
  }
}
