# Unicanvas

The board's canvas renderer, restored from the original client, where it was
plain JavaScript compiled into the ClojureScript bundle
(`src/recovered/main.js` lines ~338632-341243 and ~501347-503030). Property
names were mangled by the Closure compiler; they are renamed here from their
use. Op names (`ClearRect`, `FillRect`, …) and public options survive verbatim.

Drawing is recorded as arrays of ops (`[OP.FillRect, x, y, w, h]`) and replayed
onto tiles, sprites, and the onscreen canvas.

Classes are written as `const X = class X {…}`: in shadow-cljs dev builds
each module is evaluated separately and a top-level `class` declaration would
stay local to its module, while Closure turns `const` into a global `var`.
