# Security

## Reporting a vulnerability

Please do not open a public issue. Use
[Report a vulnerability](https://github.com/Bijnagte/recordbuf/security/advisories/new) on the repository's Security tab,
which only the maintainer can read. A message or schema that shows the problem helps most.

## Supported versions

Fixes go into the latest release. recordbuf is before 1.0, so there are no maintenance releases for older ones.

## What counts

Generated records read data from outside, so these are vulnerabilities:

- A protobuf, JSON or Avro message that makes a decode hang, run out of memory far beyond the size of the message, or
  overflow the stack.
- A protobuf message that makes a decode throw anything but an `IOException` or a `RecordViolationException`.
- A message that decodes to other values than it holds.

The [decode limits](https://bijnagte.github.io/recordbuf/reference/decode-limits/) page has the limits a decode enforces.
The generator runs on your own `.proto` files at build time and treats them as trusted.
