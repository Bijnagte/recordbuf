---
title: "Escaping string and char literals in generated Java: octal for control characters, never \\u"
date: "2026-12-10"
category: "docs/solutions/design-patterns"
module: "bijnagte.recordbuf.codegen"
problem_type: design_pattern
component: codegen
severity: high
applies_when:
  - "Generated code writes a string or char literal whose text comes from a .proto (option values, names, comments)"
  - "Changing StringLiteral.escape or escapeChar, or adding another literal kind to the codegen AST"
  - "Reviewing a generator change for injection through user-supplied text"
tags:
  - codegen
  - escaping
  - unicode-escape
  - string-literal
  - injection
  - java-annotation
---

# Escaping string and char literals in generated Java: octal for control characters, never \u

## Context

The `*_java_annotation` options now carry typed values, so text from a `.proto` reaches generated string and char literals (PR #49). That text can hold any Unicode character. In the old design the author wrote Java source in a string, and a hand-written lexer guarded it. Replacing that lexer made the escaper the only guard, so it has to handle every code point. The obvious way to escape an awkward character, `\uXXXX`, is the one way that breaks.

## Guidance

`StringLiteral.escape` and `StringLiteral.escapeChar` in `codegen/src/main/java/bijnagte/recordbuf/codegen/source/StringLiteral.java` own all literal escaping. Generator code never builds literal text itself: strings go through `J.str` (rendered with `escape`), and a char is written as `"'" + StringLiteral.escapeChar(c) + "'"` through `J.lit`. The rules:

| Character | Written as | Why |
|---|---|---|
| `\`, and `"` (string) or `'` (char) | `\\`, `\"`, `\'` | The usual escapes |
| LF, CR, tab | `\n`, `\r`, `\t` | Named escapes |
| Any other C0 control (U+0000–U+001F) or DEL (U+007F) | Three-digit octal: `\000`, `\007`, `\177` | Never `\u`; always three digits |
| Format characters (category Cf: bidi controls U+202A–U+202E and U+2066–U+2069, zero-width space, …) | `\uXXXX` | Keeps the source readable and blocks "Trojan Source" reordering; safe for these code points only |
| Everything else | As is | |

Two rules carry the weight:

1. **A control character never gets a unicode escape.** javac translates `\uXXXX` to the raw character before it lexes anything (JLS 3.3). A generated `\u000a` becomes a real line break inside the literal, which ends the literal and is a compile error. `\u0022` closes the string early, and the text after it becomes Java source. Octal escapes are lexed as escapes inside the literal, so they are safe.
2. **Octal escapes always have three digits.** An octal escape takes up to three digits. A NUL followed by the text `1` written as `\0` + `1` reads as `\01`, which is a different character. `\000` + `1` is unambiguous.

A `\u` already present in the user's text is safe. Every backslash in the text is written doubled, so the `u` follows an even run of backslashes, and javac only expands an escape after an odd run. That same doubling is why the `\u` escapes the escaper writes for format characters are still expanded.

Non-BMP characters need nothing special: each UTF-16 unit is either an ordinary character or, for a Cf code point outside the BMP, escaped unit by unit. A lone surrogate never arrives from protobuf-java, which decodes invalid UTF-8 to U+FFFD.

## Why This Matters

With these rules, no text from a `.proto` can end a literal or inject Java. Before the change, `StringLiteral.escape` escaped only `\`, `"`, LF, CR and tab, so a NUL, a BEL or an RLO went into the source raw. That was harmless while no option text reached a literal, but it is not harmless once any user-supplied string does.

The failure is easy to reintroduce. Someone "fixing" an unreadable control character in generated output will naturally reach for `\uXXXX`. That compiles for most characters and breaks for exactly the dangerous ones (line terminators, quotes, backslash).

## When to Apply

- Any new place where text from a `.proto` lands inside a generated literal: route it through `J.str` or `escapeChar`, never through `J.lit` with text you built yourself.
- Any change to `StringLiteral`: the `\u` exception must stay limited to Cf characters (none of them is a line terminator, a quote or a backslash).
- Javadoc and comments are a different context with different rules (`\u` becomes `&#92;u` there); see the codegen doc in Related.

## Examples

Text in the `.proto` value, and the literal recordbuf writes:

```text
tab, NUL, BEL     "a\tb\000\007"      not "a\tb\u0000\u0007"
NUL then digit    "\0001"             not "\01" (a different character)
user's own \u0022 "\\u0022"           the even run of backslashes keeps it literal
RLO (U+202E)      "\u202E"            safe: U+202E is not a line terminator or quote
char '            '\''
char newline      '\n'
```

The tests in `codegen/src/test/java/bijnagte/recordbuf/codegen/source/StringLiteralTest.java` and `AnnotationArgLiteralTest.java` pin these cases.

## Related

- `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md`: the `J` facade, typed templates, and the Javadoc escape rules
- `docs/plans/2026-12-09-001-refactor-structured-java-annotation-options-plan.md`: KTD6 and KTD7
- PR #49: structured values for the java annotation options
