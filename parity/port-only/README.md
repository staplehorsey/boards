# Port-only scenarios

These drive features the reference build can't show locally (its tabbed
folder never finishes loading), so they have no reference to compare with.
They live outside `parity/scenarios/` to keep them out of the parity total.
Run them with `node parity/port-only.mjs [--only name]`: each passes when it
finishes without a failure or page error, and checks what it expects itself.
