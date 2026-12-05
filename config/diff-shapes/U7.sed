# U7 diff shapes; see docs/plans/2026-12-05-001-javadoc-diff-shapes-U7.md
# Shape U7-1: a GraphQL wiring's configure() Javadoc names the proto file as {@code file.proto}
# (it was plain text). Google Java Format reflows the longer text, so the whole comment is joined
# and folded back to one line, with the {@code} wrapper removed.
/^ *\/\*\*$/{
N
/\n *\* Registers the data fetchers, type resolvers/{
:join
/\*\/$/!{
N
b join
}
s/\n *\*\/$/ *\//
s/^ *\/\*\*\n *\* /  \/** /
s/\n *\* / /g
s/\{@code ([^}]*)\}/\1/
}
}
s/^( *\/\*\* Registers the data fetchers.* of )\{@code ([^}]*)\}\./\1\2./
# Shape U7-2: a generated gRPC method's fallback Javadoc names the rpc as {@code Rpc} (it was plain
# text): "The descriptor of the {@code Say} rpc." and "The {@code Say} rpc."
s/\{@code ([A-Za-z0-9_]+)\} rpc\./\1 rpc./
