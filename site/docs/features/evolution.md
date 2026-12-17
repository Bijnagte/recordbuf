# Evolution and compatibility

Keep old clients working while your schema grows: an unknown-field carrier lets fields from a newer
schema survive a decode/encode round trip, and a golden-file matrix proves the behaviour.

The full guide — the unknown-field carrier, the evolution tests, and how to see it for yourself —
lands in the next increment.