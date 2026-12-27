package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.Oneof;

/**
 * The Java of one member of a oneof when it is set: an <em>identity</em> member is a case itself,
 * any other is held by a record nested in the oneof's interface. Every writer that tests, reads or
 * makes a case asks here, so none decides between the two on its own.
 */
public final class OneofCase {

  private OneofCase() {}

  /** The type that is set for {@code member}: its own type, or the record that holds its value. */
  public static TypeRef type(Oneof oneof, Field member) {
    return oneof.isIdentity(member) ? member.type() : holder(oneof, member);
  }

  /** The record that holds the value of a member that is no identity case. */
  public static TypeRef.Named holder(Oneof oneof, Field member) {
    return oneof.iface().sub(Oneof.valueRecordName(member));
  }

  /** The member's value, read from {@code set}, which has {@link #type}. */
  public static RawExpr value(Oneof oneof, Field member, RawExpr set) {
    return oneof.isIdentity(member) ? set : J.raw("@E0.value()", set);
  }

  /** What to set the oneof to for the member to have {@code value}. */
  public static RawExpr of(Oneof oneof, Field member, RawExpr value) {
    return oneof.isIdentity(member) ? value : J.raw("new @T0(@E1)", holder(oneof, member), value);
  }
}
