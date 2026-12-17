# Validation

Constrain your records at the boundary — required, not-blank, in-range — without pulling in a
validation library. The constraints live on the `.proto`, and the generated record enforces them
when you build it.

The full guide — the starting `.proto`, the generated record's validation, the failure shape when a
required field is missing, and how to see it for yourself — lands in the next increment.