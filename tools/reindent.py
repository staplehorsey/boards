#!/usr/bin/env python3
"""Re-indents Clojure source (cljfmt-like): block forms indent 2, calls align
to their first argument, collections indent 1. Usage: reindent.py FILE..."""
import sys

BLOCK = {'if', 'if-not', 'if-let', 'if-some', 'when', 'when-not', 'when-let', 'when-some', 'let', 'loop',
         'fn', 'defn', 'defn-', 'def', 'defmethod', 'defmulti', 'case', 'cond', 'condp', 'doseq',
         'for', 'binding', 'try', 'catch', 'finally', 'ns', 'comment', 'letfn', 'reify', 'deftype',
         'defrecord', 'defprotocol', 'extend-type', 'dotimes', 'with-let', 'defonce', 'cond->', 'cond->>',
         '->', '->>', 'some->', 'some->>', 'as->', 'doto'}

def reindent(src):
    out, stack = [], []  # stack of (col, head, first_arg_col)
    in_str = False
    for raw in src.split('\n'):
        line = raw.lstrip(' ') if not in_str else raw
        if not in_str and stack and line:
            col, head, arg_col, kind = stack[-1]
            if kind != '(':
                ind = col + 1
            elif head is None:
                ind = col + 1
            elif head in BLOCK or head.startswith('def'):
                ind = col + 2
            elif arg_col is not None:
                ind = arg_col
            else:
                ind = col + 1
            line = ' ' * ind + line
        elif not in_str and not stack:
            line = raw
        out.append(line)
        # scan
        i = 0
        while i < len(line):
            ch = line[i]
            if in_str:
                if ch == '\\': i += 2; continue
                if ch == '"': in_str = False
            elif ch == '"': in_str = True
            elif ch == ';': break
            elif ch == '\\': i += 2; continue
            elif ch in '([{':
                kind = ch
                j = i + 1
                head = None; arg_col = None
                if ch == '(':
                    k = j
                    while k < len(line) and line[k] not in ' )]}([{"\n': k += 1
                    head = line[j:k] or None
                    while k < len(line) and line[k] == ' ': k += 1
                    if head and k < len(line) and line[k] not in ')]}': arg_col = k
                stack.append((i, head, arg_col, kind))
            elif ch in ')]}':
                if stack: stack.pop()
            i += 1
    return '\n'.join(out)

for path in sys.argv[1:]:
    with open(path) as f: s = f.read()
    with open(path, 'w') as f: f.write(reindent(s))
