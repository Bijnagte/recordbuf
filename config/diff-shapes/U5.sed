# Normalizations for the Javadoc shapes U5 records in
# docs/plans/2026-12-05-001-javadoc-diff-shapes-U5.md. Each rule maps the NEW form back to the
# baseline form (and is harmless on baseline text). Applied by
#   config/generated-source-diff.sh compare <baseline> <check> config/diff-shapes/U5.sed
#
# Shape 1: a Javadoc is re-wrapped when a {@code} tag changes its length. Every comment line that
# continues a comment is joined onto the line before it, on both sides.
:slurp
$!{
N
b slurp
}
s/\n[ ]*\* +([^\/])/ \1/g
s/\n[ ]*\*\// *\//g
# Shape 2: a name in a generated description renders as {@code name} instead of plain text.
s/(Wire codec for the )\{@code ([^}]*)\}( record\.)/\1\2\3/g
s/(Auto-generated enum for the )\{@code ([^}]*)\}( proto enum\.)/\1\2\3/g
s/(Enum constant )\{@code ([^}]*)\}\./\1\2./g
s/(Auto-generated codec for the )\{@code ([^}]*)\}( map entry\.)/\1\2\3/g
s/(Auto-generated record for the )\{@code ([^}]*)\}( proto message\.)/\1\2\3/g
s/(Auto-generated record for the )\{@code ([^}]*)\}( map entry\.)/\1\2\3/g
s/(Auto-generated record for the )\{@code ([^}]*)\}( oneof value\.)/\1\2\3/g
s/(Auto-generated sealed interface for the )\{@code ([^}]*)\}( oneof\.)/\1\2\3/g
s/(The JSON value of the )\{@code ([^}]*)\}( oneof case,)/\1\2\3/g
s/(The JSON discriminator of the )\{@code ([^}]*)\}( oneof:)/\1\2\3/g
s/(Fluent, value-only builder for the )\{@code ([^}]*)\}( record\.)/\1\2\3/g
s/(Builds a )\{@code ([^}]*)\}( record\.)/\1\2\3/g
s/(between )\{@code ([^}]*)\}( \(record\) and )\{@code ([^}]*)\}( \(protobuf-java\), generated from )\{@code ([^}]*)\}\./\1\2\3\4\5\6./g
s/(Static factory for a fresh )\{@code ([^}]*)\}( \{@link Builder\})/\1\2\3/g
# Shape 3: the builder() description links Builder#build() as a code span.
s/then call \{@code Builder\.build\(\)\}\./then call {@link Builder#build()}./g
# Shape 4: the compact-constructor description names the new keyword as a code span, not backticks.
s/\(a direct \{@code new\},/(a direct `new`,/g
# Shape 5: the record description of a record with a codec had a doubled period.
s/proto message\.\. /proto message. /g
