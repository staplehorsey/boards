// Browser globals some libraries read at load time (thi.ng/typedarrays checks `self`).
globalThis.self ??= globalThis;
