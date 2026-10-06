// emoji-mart (MIT), the module the original client bundles for its emoji
// picker, taken from the recovered bundle (module 695) as it is.
const module = {exports: {}};
(function (d, z, w) {
    function r(va, Sa, $a, ub) {
      Object.defineProperty(va, Sa, {
        get: $a,
        set: ub,
        enumerable: !0,
        configurable: !0
      });
    }
    function f(va, Sa) {
      for (var $a in Sa) va[$a] = Sa[$a];
      return va;
    }
    function k(va) {
      va && va.parentNode && va.parentNode.removeChild(va);
    }
    function n(va, Sa, $a) {
      var ub, Nb, nc, Tc = {};
      for (nc in Sa) "key" == nc ? ub = Sa[nc] : "ref" == nc ? Nb = Sa[nc] : Tc[nc] = Sa[nc];
      if ((arguments.length > 2 && (Tc.children = arguments.length > 3 ? Pb.call(arguments, 2) : $a), "function" == typeof va && null != va.defaultProps)) for (nc in va.defaultProps) void 0 === Tc[nc] && (Tc[nc] = va.defaultProps[nc]);
      return p(va, Tc, ub, Nb, null);
    }
    function p(va, Sa, $a, ub, Nb) {
      va = {
        type: va,
        props: Sa,
        key: $a,
        ref: ub,
        __k: null,
        __: null,
        __b: 0,
        __e: null,
        __c: null,
        constructor: void 0,
        __v: null == Nb ? ++fd : Nb,
        __i: -1,
        __u: 0
      };
      return (null == Nb && null != mc.vnode && mc.vnode(va), va);
    }
    function q() {
      return {
        current: null
      };
    }
    function h(va) {
      return va.children;
    }
    function l(va, Sa) {
      this.props = va;
      this.context = Sa;
    }
    function t(va, Sa) {
      if (null == Sa) return va.__ ? t(va.__, va.__i + 1) : null;
      for (var $a; Sa < va.__k.length; Sa++) if (null != ($a = va.__k[Sa]) && null != $a.__e) return $a.__e;
      return "function" == typeof va.type ? t(va) : null;
    }
    function v(va) {
      var Sa, $a;
      if (null != (va = va.__) && null != va.__c) {
        va.__e = va.__c.base = null;
        for (Sa = 0; Sa < va.__k.length; Sa++) if (null != ($a = va.__k[Sa]) && null != $a.__e) {
          va.__e = va.__c.base = $a.__e;
          break;
        }
        return v(va);
      }
    }
    function y(va) {
      (!va.__d && (va.__d = !0) && Oc.push(va) && !A.__r++ || Hb != mc.debounceRendering) && ((Hb = mc.debounceRendering) || tc)(A);
    }
    function A() {
      for (var va, Sa, $a, ub, Nb, nc, Tc, Ed = 1; Oc.length; ) (Oc.length > Ed && Oc.sort(pc), va = Oc.shift(), Ed = Oc.length, va.__d && ($a = void 0, Nb = (ub = (Sa = va).__v).__e, nc = [], Tc = [], Sa.__P && (($a = f({}, ub)).__v = ub.__v + 1, mc.vnode && mc.vnode($a), L(Sa.__P, $a, ub, Sa.__n, Sa.__P.namespaceURI, 32 & ub.__u ? [Nb] : null, nc, null == Nb ? t(ub) : Nb, !!(32 & ub.__u), Tc), $a.__v = ub.__v, $a.__.__k[$a.__i] = $a, P(nc, $a, Tc), $a.__e != Nb && v($a))));
      A.__r = 0;
    }
    function C(va, Sa, $a, ub, Nb, nc, Tc, Ed, le, Td, bg) {
      var nd, kf, og, Uk, ao, Wl;
      ub = ub && ub.__k || Ta;
      var Di = Sa.length, Wg, rh, mm, ip = ub.length, Ko = ip, Qp = 0;
      $a.__k = Array(Di);
      for (Wg = 0; Wg < Di; Wg++) if (null != (rh = Sa[Wg]) && "boolean" != typeof rh && "function" != typeof rh) {
        var jp = Wg + Qp;
        (rh = $a.__k[Wg] = "string" == typeof rh || "number" == typeof rh || "bigint" == typeof rh || rh.constructor == String ? p(null, rh, null, null, null) : Eb(rh) ? p(h, {
          children: rh
        }, null, null, null) : null == rh.constructor && rh.__b > 0 ? p(rh.type, rh.props, rh.key, rh.ref ? rh.ref : null, rh.__v) : rh).__ = $a;
        rh.__b = $a.__b + 1;
        var Ck = null;
        var ru = rh;
        a: {
          var xn;
          var Rp = rh.key;
          var xx = rh.type, or = ub[jp];
          var su = null != or && 0 == (2 & or.__u);
          if (null === or && null == rh.key || su && Rp == or.key && xx == or.type) Rp = jp; else {
            if (Ko > (su ? 1 : 0)) {
              var Gv = jp - 1;
              for (xn = jp + 1; Gv >= 0 || xn < ub.length; ) if (null != (or = ub[su = Gv >= 0 ? Gv-- : xn++]) && 0 == (2 & or.__u) && Rp == or.key && xx == or.type) {
                Rp = su;
                break a;
              }
            }
            Rp = -1;
          }
        }
        -1 != (mm = ru.__i = Rp) && (Ko--, (Ck = ub[mm]) && (Ck.__u |= 2));
        null == Ck || null == Ck.__v ? (-1 == mm && (Di > ip ? Qp-- : Di < ip && Qp++), "function" != typeof rh.type && (rh.__u |= 4)) : mm != jp && (mm == jp - 1 ? Qp-- : mm == jp + 1 ? Qp++ : (mm > jp ? Qp-- : Qp++, rh.__u |= 4));
      } else $a.__k[Wg] = null;
      if (Ko) for (Wg = 0; Wg < ip; Wg++) null != (Ck = ub[Wg]) && 0 == (2 & Ck.__u) && (Ck.__e == le && (le = t(Ck)), S(Ck, Ck));
      for (Sa = 0; Sa < Di; Sa++) null != (kf = $a.__k[Sa]) && (nd = -1 == kf.__i ? fb : ub[kf.__i] || fb, kf.__i = Sa, ao = L(va, kf, nd, Nb, nc, Tc, Ed, le, Td, bg), og = kf.__e, kf.ref && nd.ref != kf.ref && (nd.ref && W(nd.ref, null, kf), bg.push(kf.ref, kf.__c || og, kf)), null == Uk && null != og && (Uk = og), (Wl = !!(4 & kf.__u)) || nd.__k === kf.__k ? le = E(kf, le, va, Wl) : "function" == typeof kf.type && void 0 !== ao ? le = ao : og && (le = og.nextSibling), kf.__u &= -7);
      return ($a.__e = Uk, le);
    }
    function E(va, Sa, $a, ub) {
      var Nb;
      if ("function" == typeof va.type) {
        var nc = va.__k;
        for (Nb = 0; nc && Nb < nc.length; Nb++) nc[Nb] && (nc[Nb].__ = va, Sa = E(nc[Nb], Sa, $a, ub));
        return Sa;
      }
      va.__e != Sa && (ub && (Sa && va.type && !Sa.parentNode && (Sa = t(va)), $a.insertBefore(va.__e, Sa || null)), Sa = va.__e);
      do Sa = Sa && Sa.nextSibling; while (null != Sa && 8 == Sa.nodeType);
      return Sa;
    }
    function J(va, Sa) {
      return (Sa = Sa || [], null == va || "boolean" == typeof va || (Eb(va) ? va.some(function ($a) {
        J($a, Sa);
      }) : Sa.push(va)), Sa);
    }
    function H(va, Sa, $a) {
      "-" == Sa[0] ? va.setProperty(Sa, null == $a ? "" : $a) : va[Sa] = null == $a ? "" : "number" != typeof $a || hb.test(Sa) ? $a : $a + "px";
    }
    function I(va, Sa, $a, ub, Nb) {
      a: if ("style" == Sa) if ("string" == typeof $a) va.style.cssText = $a; else {
        if (("string" == typeof ub && (va.style.cssText = ub = ""), ub)) for (Sa in ub) $a && (Sa in $a) || H(va.style, Sa, "");
        if ($a) for (Sa in $a) ub && $a[Sa] == ub[Sa] || H(va.style, Sa, $a[Sa]);
      } else if ("o" == Sa[0] && "n" == Sa[1]) {
        Nb = Sa != (Sa = Sa.replace(Gc, "$1"));
        var nc = Sa.toLowerCase();
        Sa = (nc in va) || "onFocusOut" == Sa || "onFocusIn" == Sa ? nc.slice(2) : Sa.slice(2);
        va.l || (va.l = {});
        (va.l[Sa + Nb] = $a) ? ub ? $a.u = ub.u : ($a.u = ya, va.addEventListener(Sa, Nb ? ib : Ua, Nb)) : va.removeEventListener(Sa, Nb ? ib : Ua, Nb);
      } else {
        if ("http://www.w3.org/2000/svg" == Nb) Sa = Sa.replace(/xlink(H|:h)/, "h").replace(/sName$/, "s"); else if ("width" != Sa && "height" != Sa && "href" != Sa && "list" != Sa && "form" != Sa && "tabIndex" != Sa && "download" != Sa && "rowSpan" != Sa && "colSpan" != Sa && "role" != Sa && "popover" != Sa && (Sa in va)) try {
          va[Sa] = null == $a ? "" : $a;
          break a;
        } catch (Tc) {}
        "function" == typeof $a || (null == $a || !1 === $a && "-" != Sa[4] ? va.removeAttribute(Sa) : va.setAttribute(Sa, "popover" == Sa && 1 == $a ? "" : $a));
      }
    }
    function G(va) {
      return function (Sa) {
        if (this.l) {
          var $a = this.l[Sa.type + va];
          if (null == Sa.t) Sa.t = ya++; else if (Sa.t < $a.u) return;
          return $a(mc.event ? mc.event(Sa) : Sa);
        }
      };
    }
    function L(va, Sa, $a, ub, Nb, nc, Tc, Ed, le, Td) {
      var bg, nd, kf, og, Uk, ao, Wl, Di, Wg, rh, mm, ip, Ko, Qp, jp, Ck = Sa.type;
      if (null != Sa.constructor) return null;
      128 & $a.__u && (le = !!(32 & $a.__u), nc = [Ed = Sa.__e = $a.__e]);
      (bg = mc.__b) && bg(Sa);
      a: if ("function" == typeof Ck) try {
        if ((Di = Sa.props, Wg = ("prototype" in Ck) && Ck.prototype.render, rh = (bg = Ck.contextType) && ub[bg.__c], mm = bg ? rh ? rh.props.value : bg.__ : ub, $a.__c ? Wl = (nd = Sa.__c = $a.__c).__ = nd.__E : (Wg ? Sa.__c = nd = new Ck(Di, mm) : (Sa.__c = nd = new l(Di, mm), nd.constructor = Ck, nd.render = Y), rh && rh.sub(nd), nd.props = Di, nd.state || (nd.state = {}), nd.context = mm, nd.__n = ub, kf = nd.__d = !0, nd.__h = [], nd._sb = []), Wg && null == nd.__s && (nd.__s = nd.state), Wg && null != Ck.getDerivedStateFromProps && (nd.__s == nd.state && (nd.__s = f({}, nd.__s)), f(nd.__s, Ck.getDerivedStateFromProps(Di, nd.__s))), og = nd.props, Uk = nd.state, nd.__v = Sa, kf)) (Wg && null == Ck.getDerivedStateFromProps && null != nd.componentWillMount && nd.componentWillMount(), Wg && null != nd.componentDidMount && nd.__h.push(nd.componentDidMount)); else {
          if ((Wg && null == Ck.getDerivedStateFromProps && Di !== og && null != nd.componentWillReceiveProps && nd.componentWillReceiveProps(Di, mm), !nd.__e && null != nd.shouldComponentUpdate && !1 === nd.shouldComponentUpdate(Di, nd.__s, mm) || Sa.__v == $a.__v)) {
            Sa.__v != $a.__v && (nd.props = Di, nd.state = nd.__s, nd.__d = !1);
            Sa.__e = $a.__e;
            Sa.__k = $a.__k;
            Sa.__k.some(function (xn) {
              xn && (xn.__ = Sa);
            });
            for (ip = 0; ip < nd._sb.length; ip++) nd.__h.push(nd._sb[ip]);
            nd._sb = [];
            nd.__h.length && Tc.push(nd);
            break a;
          }
          null != nd.componentWillUpdate && nd.componentWillUpdate(Di, nd.__s, mm);
          Wg && null != nd.componentDidUpdate && nd.__h.push(function () {
            nd.componentDidUpdate(og, Uk, ao);
          });
        }
        if ((nd.context = mm, nd.props = Di, nd.__P = va, nd.__e = !1, Ko = mc.__r, Qp = 0, Wg)) {
          nd.state = nd.__s;
          nd.__d = !1;
          Ko && Ko(Sa);
          bg = nd.render(nd.props, nd.state, nd.context);
          for (jp = 0; jp < nd._sb.length; jp++) nd.__h.push(nd._sb[jp]);
          nd._sb = [];
        } else {
          do (nd.__d = !1, Ko && Ko(Sa), bg = nd.render(nd.props, nd.state, nd.context), nd.state = nd.__s); while (nd.__d && ++Qp < 25);
        }
        nd.state = nd.__s;
        null != nd.getChildContext && (ub = f(f({}, ub), nd.getChildContext()));
        Wg && !kf && null != nd.getSnapshotBeforeUpdate && (ao = nd.getSnapshotBeforeUpdate(og, Uk));
        var ru = bg;
        null != bg && bg.type === h && null == bg.key && (ru = Q(bg.props.children));
        Ed = C(va, Eb(ru) ? ru : [ru], Sa, $a, ub, Nb, nc, Tc, Ed, le, Td);
        nd.base = Sa.__e;
        Sa.__u &= -161;
        nd.__h.length && Tc.push(nd);
        Wl && (nd.__E = nd.__ = null);
      } catch (xn) {
        if ((Sa.__v = null, le || null != nc)) if (xn.then) {
          for (Sa.__u |= le ? 160 : 128; Ed && 8 == Ed.nodeType && Ed.nextSibling; ) Ed = Ed.nextSibling;
          nc[nc.indexOf(Ed)] = null;
          Sa.__e = Ed;
        } else {
          for (va = nc.length; va--; ) k(nc[va]);
          O(Sa);
        } else (Sa.__e = $a.__e, Sa.__k = $a.__k, xn.then || O(Sa));
        mc.__e(xn, Sa, $a);
      } else null == nc && Sa.__v == $a.__v ? (Sa.__k = $a.__k, Sa.__e = $a.__e) : Ed = Sa.__e = N($a.__e, Sa, $a, ub, Nb, nc, Tc, le, Td);
      return ((bg = mc.diffed) && bg(Sa), 128 & Sa.__u ? void 0 : Ed);
    }
    function O(va) {
      va && va.__c && (va.__c.__e = !0);
      va && va.__k && va.__k.forEach(O);
    }
    function P(va, Sa, $a) {
      for (var ub = 0; ub < $a.length; ub++) W($a[ub], $a[++ub], $a[++ub]);
      mc.__c && mc.__c(Sa, va);
      va.some(function (Nb) {
        try {
          (va = Nb.__h, Nb.__h = [], va.some(function (nc) {
            nc.call(Nb);
          }));
        } catch (nc) {
          mc.__e(nc, Nb.__v);
        }
      });
    }
    function Q(va) {
      return "object" != typeof va || null == va || va.__b && va.__b > 0 ? va : Eb(va) ? va.map(Q) : f({}, va);
    }
    function N(va, Sa, $a, ub, Nb, nc, Tc, Ed, le) {
      var Td, bg, nd, kf, og, Uk, ao, Wl = $a.props, Di = Sa.props, Wg = Sa.type;
      if (("svg" == Wg ? Nb = "http://www.w3.org/2000/svg" : "math" == Wg ? Nb = "http://www.w3.org/1998/Math/MathML" : Nb || (Nb = "http://www.w3.org/1999/xhtml"), null != nc)) for (Td = 0; Td < nc.length; Td++) if ((og = nc[Td]) && ("setAttribute" in og) == !!Wg && (Wg ? og.localName == Wg : 3 == og.nodeType)) {
        va = og;
        nc[Td] = null;
        break;
      }
      if (null == va) {
        if (null == Wg) return document.createTextNode(Di);
        va = document.createElementNS(Nb, Wg, Di.is && Di);
        Ed && (mc.__m && mc.__m(Sa, nc), Ed = !1);
        nc = null;
      }
      if (null == Wg) Wl === Di || Ed && va.data == Di || (va.data = Di); else {
        if ((nc = nc && Pb.call(va.childNodes), Wl = $a.props || fb, !Ed && null != nc)) for ((Wl = {}, Td = 0); Td < va.attributes.length; Td++) Wl[(og = va.attributes[Td]).name] = og.value;
        for (Td in Wl) if ((og = Wl[Td], "children" != Td)) "dangerouslySetInnerHTML" == Td ? nd = og : (Td in Di) || "value" == Td && ("defaultValue" in Di) || "checked" == Td && ("defaultChecked" in Di) || I(va, Td, null, og, Nb);
        for (Td in Di) (og = Di[Td], "children" == Td ? kf = og : "dangerouslySetInnerHTML" == Td ? bg = og : "value" == Td ? Uk = og : "checked" == Td ? ao = og : Ed && "function" != typeof og || Wl[Td] === og || I(va, Td, og, Wl[Td], Nb));
        if (bg) (Ed || nd && (bg.__html == nd.__html || bg.__html == va.innerHTML) || (va.innerHTML = bg.__html), Sa.__k = []); else if ((nd && (va.innerHTML = ""), C("template" == Sa.type ? va.content : va, Eb(kf) ? kf : [kf], Sa, $a, ub, "foreignObject" == Wg ? "http://www.w3.org/1999/xhtml" : Nb, nc, Tc, nc ? nc[0] : $a.__k && t($a, 0), Ed, le), null != nc)) for (Td = nc.length; Td--; ) k(nc[Td]);
        Ed || (Td = "value", "progress" == Wg && null == Uk ? va.removeAttribute("value") : null != Uk && (Uk !== va[Td] || "progress" == Wg && !Uk || "option" == Wg && Uk != Wl[Td]) && I(va, Td, Uk, Wl[Td], Nb), Td = "checked", null != ao && ao != va[Td] && I(va, Td, ao, Wl[Td], Nb));
      }
      return va;
    }
    function W(va, Sa, $a) {
      try {
        if ("function" == typeof va) {
          var ub = "function" == typeof va.__u;
          ub && va.__u();
          ub && null == Sa || (va.__u = va(Sa));
        } else va.current = Sa;
      } catch (Nb) {
        mc.__e(Nb, $a);
      }
    }
    function S(va, Sa, $a) {
      var ub, Nb;
      if ((mc.unmount && mc.unmount(va), (ub = va.ref) && (ub.current && ub.current != va.__e || W(ub, null, Sa)), null != (ub = va.__c))) {
        if (ub.componentWillUnmount) try {
          ub.componentWillUnmount();
        } catch (nc) {
          mc.__e(nc, Sa);
        }
        ub.base = ub.__P = null;
      }
      if (ub = va.__k) for (Nb = 0; Nb < ub.length; Nb++) ub[Nb] && S(ub[Nb], Sa, $a || "function" != typeof va.type);
      $a || k(va.__e);
      va.__c = va.__ = va.__e = void 0;
    }
    function Y(va, Sa, $a) {
      return this.constructor(va, $a);
    }
    function ha(va, Sa, $a) {
      var ub;
      Sa == document && (Sa = document.documentElement);
      mc.__ && mc.__(va, Sa);
      var Nb = (ub = "function" == typeof $a) ? null : $a && $a.__k || Sa.__k;
      var nc = [];
      var Tc = [];
      L(Sa, va = (!ub && $a || Sa).__k = n(h, null, [va]), Nb || fb, fb, Sa.namespaceURI, !ub && $a ? [$a] : Nb ? null : Sa.firstChild ? Pb.call(Sa.childNodes) : null, nc, !ub && $a ? $a : Nb ? Nb.__e : Sa.firstChild, ub, Tc);
      P(nc, va, Tc);
    }
    function aa(va, Sa, $a, ub, Nb, nc) {
      Sa || (Sa = {});
      var Tc, Ed;
      ub = Sa;
      if (("ref" in ub)) for (Ed in (ub = {}, Sa)) "ref" == Ed ? Tc = Sa[Ed] : ub[Ed] = Sa[Ed];
      Sa = {
        type: va,
        props: ub,
        key: $a,
        ref: Tc,
        __k: null,
        __: null,
        __b: 0,
        __e: null,
        __c: null,
        constructor: void 0,
        __v: --Ga,
        __i: -1,
        __u: 0,
        __source: Nb,
        __self: nc
      };
      if ("function" == typeof va && (Tc = va.defaultProps)) for (Ed in Tc) void 0 === ub[Ed] && (ub[Ed] = Tc[Ed]);
      return ((0, mc).vnode && (0, mc).vnode(Sa), Sa);
    }
    function X(va) {
      if (Zb.has(va)) return Zb.get(va);
      var Sa = sd(va);
      Zb.set(va, Sa);
      return Sa;
    }
    async function ia(va) {
      if (yh[va]) return yh[va];
      var Sa = await (await fetch(va)).json();
      return yh[va] = Sa;
    }
    function ca(va, {caller: Sa} = {}) {
      Ne || (Ne = new Promise($a => {
        vf = $a;
      }));
      va ? ka(va) : Sa && !hh && console.warn(`\`${Sa}\` requires data to be initialized first. Promise will be pending until \`init\` is called.`);
      return Ne;
    }
    async function ka(va) {
      hh = !0;
      var {emojiVersion: Sa, set: $a} = va;
      Sa || (Sa = (0, uf).emojiVersion.value);
      $a || ($a = (0, uf).set.value);
      if (Pc) {
        if ((Pc.categories = Pc.categories.filter(kf => kf.name ? !1 : !0), Pc.customEmojiIds)) for (var ub of Pc.customEmojiIds) delete Pc.emojis[ub];
      } else {
        Pc = (typeof va.data === "function" ? await va.data() : va.data) || await ia(`https://cdn.jsdelivr.net/npm/@emoji-mart/data@latest/sets/${Sa}/${$a}.json`);
        Pc.emoticons = {};
        Pc.natives = {};
        Pc.categories.unshift({
          id: "frequent",
          emojis: []
        });
        for (var Nb in Pc.aliases) if (ub = Pc.emojis[Pc.aliases[Nb]]) (ub.aliases || (ub.aliases = []), ub.aliases.push(Nb));
        Pc.originalCategories = Pc.categories;
      }
      Pc.customEmojiIds = new Set();
      Le = qa;
      if (va.custom) {
        Nb = new Set(Object.keys(Pc.emojis));
        ub = new Set();
        for (var nc in Pc.emojis) {
          var Tc = Pc.emojis[nc];
          Tc.name && ub.add(Tc.name.toLowerCase());
        }
        for (var Ed in va.custom) {
          Ed = parseInt(Ed);
          nc = va.custom[Ed];
          Tc = va.custom[Ed - 1];
          if (!nc.emojis || !nc.emojis.length) continue;
          nc.id || (nc.id = `custom_${Ed + 1}`);
          nc.name || (nc.name = Le.categories.custom);
          Tc && !nc.icon && (nc.target = Tc.target || Tc);
          Tc = [];
          for (var le of nc.emojis) {
            var Td = le.name ? le.name.toLowerCase() : "", bg = Nb.has(le.id), nd = Td && ub.has(Td);
            bg || nd || (Nb.add(le.id), Td && ub.add(Td), Tc.push(le), Pc.emojis[le.id] = le, Pc.customEmojiIds.add(le.id));
          }
          nc.emojis = Tc;
          nc.emojis.length > 0 && Pc.categories.push(nc);
        }
      }
      va.categories && (Pc.categories = Pc.originalCategories.filter(kf => va.categories.indexOf(kf.id) !== -1).sort((kf, og) => {
        kf = va.categories.indexOf(kf.id);
        og = va.categories.indexOf(og.id);
        return kf - og;
      }));
      le = Ed = null;
      $a == "native" && (Ed = (0, Bc).latestVersion(), le = va.noCountryFlags || (0, Bc).noCountryFlags());
      Nb = Pc.categories.length;
      for (ub = !1; Nb--; ) {
        nc = Pc.categories[Nb];
        if (nc.id == "frequent") {
          let {maxFrequentRows: kf, perLine: og} = va;
          kf = kf >= 0 ? kf : (0, uf).maxFrequentRows.value;
          og || (og = (0, uf).perLine.value);
          nc.emojis = (0, jf).get({
            maxFrequentRows: kf,
            perLine: og
          });
        }
        if (!nc.emojis || !nc.emojis.length) {
          Pc.categories.splice(Nb, 1);
          continue;
        }
        ({categoryIcons: Tc} = va);
        Tc && (Tc = Tc[nc.id]) && !nc.icon && (nc.icon = Tc);
        for (Tc = nc.emojis.length; Tc--; ) if ((Td = nc.emojis[Tc], Td = Td.id ? Td : Pc.emojis[Td], !Td || va.exceptEmojis && va.exceptEmojis.includes(Td.id))) nc.emojis.splice(Tc, 1); else if (Ed && Td.version > Ed) nc.emojis.splice(Tc, 1); else if (le && nc.id == "flags" && !(0, eb).includes(Td.id)) nc.emojis.splice(Tc, 1); else if (!Td.search) {
          ub = !0;
          Td.search = "," + [[Td.id, !1], [Td.name, !0], [Td.keywords, !1], [Td.emoticons, !1]].map(([kf, og]) => {
            if (kf) return (Array.isArray(kf) ? kf : [kf]).map(Uk => (og ? Uk.split(/[-|_|\s]+/) : [Uk]).map(ao => ao.toLowerCase())).flat();
          }).flat().filter(kf => kf && kf.trim()).join(",");
          if (Td.emoticons) for (let kf of Td.emoticons) Pc.emoticons[kf] || (Pc.emoticons[kf] = Td.id);
          bg = 0;
          for (let kf of Td.skins) {
            if (!kf) continue;
            bg++;
            ({native: nd} = kf);
            nd && (Pc.natives[nd] = Td.id, Td.search += `,${nd}`);
            nd = `:${Td.id}:${bg == 1 ? "" : `:skin-tone-${bg}:`}`;
            let og = kf.shortcodes || kf.shortcode;
            nd = og && String(og).trim() ? String(og) : nd;
            kf.shortcodes = nd;
            kf.shortcode = nd;
          }
        }
      }
      ub && (0, Ra).reset();
      vf();
    }
    function Z(va, Sa, $a) {
      va || (va = {});
      var ub = {};
      for (let Nb in Sa) ub[Nb] = da(Nb, va, Sa, $a);
      return ub;
    }
    function da(va, Sa, $a, ub) {
      $a = $a[va];
      va = ub && ub.getAttribute(va) || (Sa[va] !== null && Sa[va] !== void 0 ? Sa[va] : null);
      if (!$a) return va;
      va !== null && $a.value && typeof $a.value !== typeof va && (va = typeof $a.value == "boolean" ? va == "false" ? !1 : !0 : $a.value.constructor(va));
      $a.transform && va && (va = $a.transform(va));
      if (va == null || $a.choices && $a.choices.indexOf(va) == -1) va = $a.value;
      return va;
    }
    function ja(va) {
      var Sa = va.toLowerCase().replace(/(\w)-/, "$1 ").split(/[\s|,]+/).filter((Nb, nc, Tc) => Nb.trim() && Tc.indexOf(Nb) == nc);
      if (!Sa.length) return {
        results: [],
        scores: {}
      };
      var $a = Ka || (Ka = Object.values((0, Pc).emojis));
      va = [];
      var ub = {};
      for (let Nb of Sa) {
        if (!$a.length) break;
        va = [];
        ub = {};
        for (let nc of $a) {
          if (!nc.search) continue;
          Sa = nc.search.indexOf(`,${Nb}`);
          Sa != -1 && (va.push(nc), ub[nc.id] || (ub[nc.id] = 0), ub[nc.id] += nc.id == Nb ? 0 : Sa + 1);
        }
        $a = va;
      }
      return {
        results: va,
        scores: ub
      };
    }
    function la(va, Sa) {
      var {results: $a, scores: ub} = va;
      if (!$a || $a.length < 2) return $a;
      $a.sort((Nb, nc) => {
        var Tc = ub[Nb.id], Ed = ub[nc.id];
        return Tc == Ed ? Nb.id.localeCompare(nc.id) : Tc - Ed;
      });
      return $a.length > Sa ? $a.slice(0, Sa) : $a;
    }
    function Aa(va, Sa) {
      return Array.isArray(va) && Array.isArray(Sa) && va.length === Sa.length && va.every(($a, ub) => $a == Sa[ub]);
    }
    async function ua(va = 1) {
      for (let Sa in [...Array(va).keys()]) await new Promise(requestAnimationFrame);
    }
    function ma(va, {skinIndex: Sa = 0} = {}) {
      var $a;
      ($a = va.skins[Sa]) || (Sa = 0, $a = va.skins[Sa]);
      var ub = {
        id: va.id,
        name: va.name,
        native: $a.native,
        unified: $a.unified,
        keywords: va.keywords,
        shortcodes: $a.shortcodes || va.shortcodes
      };
      va.skins.length > 1 && (ub.skin = Sa + 1);
      $a.src && (ub.src = $a.src);
      va.aliases && va.aliases.length && (ub.aliases = va.aliases);
      va.emoticons && va.emoticons.length && (ub.emoticons = va.emoticons);
      return ub;
    }
    async function Oa(va) {
      var Sa = await (0, Ra).search(va, {
        maxResults: 1,
        caller: "getEmojiDataFromNative"
      });
      if (!Sa || !Sa.length) return null;
      Sa = Sa[0];
      var $a = 0;
      for (let ub of Sa.skins) {
        if (ub.native == va) break;
        $a++;
      }
      return ma(Sa, {
        skinIndex: $a
      });
    }
    function xa(va) {
      var {id: Sa, skin: $a, emoji: ub} = va;
      if (va.shortcodes) {
        var Nb = va.shortcodes.match((0, Ra).SHORTCODES_REGEX);
        Nb && (Sa = Nb[1], Nb[2] && ($a = Nb[2]));
      }
      ub || (ub = (0, Ra).get(Sa || va.native));
      if (!ub) return va.fallback;
      Nb = ub.skins[$a - 1] || ub.skins[0];
      var nc = Nb.src || (va.set === "native" || va.spritesheet ? void 0 : typeof va.getImageURL === "function" ? va.getImageURL(va.set, Nb.unified) : `https://cdn.jsdelivr.net/npm/emoji-datasource-${va.set}@15.0.1/img/${va.set}/64/${Nb.unified}.png`), Tc = typeof va.getSpritesheetURL === "function" ? va.getSpritesheetURL(va.set) : `https://cdn.jsdelivr.net/npm/emoji-datasource-${va.set}@15.0.1/img/${va.set}/sheets-256/64.png`;
      return aa("span", {
        class: "emoji-mart-emoji",
        "data-emoji-set": va.set,
        children: nc ? aa("img", {
          style: {
            maxWidth: va.size || "1em",
            maxHeight: va.size || "1em",
            display: "inline-block"
          },
          alt: Nb.native || Nb.shortcodes,
          src: nc
        }) : va.set == "native" ? aa("span", {
          style: {
            fontSize: va.size,
            fontFamily: '"EmojiMart", "Segoe UI Emoji", "Segoe UI Symbol", "Segoe UI", "Apple Color Emoji", "Twemoji Mozilla", "Noto Color Emoji", "Android Emoji"'
          },
          children: Nb.native
        }) : aa("span", {
          style: {
            display: "block",
            width: va.size,
            height: va.size,
            backgroundImage: `url(${Tc})`,
            backgroundSize: `${100 * (0, Pc).sheet.cols}% ${100 * (0, Pc).sheet.rows}%`,
            backgroundPosition: `${100 / ((0, Pc).sheet.cols - 1) * Nb.x}% ${100 / ((0, Pc).sheet.rows - 1) * Nb.y}%`
          }
        })
      });
    }
    function Ma() {
      for (var va; va = ud.shift(); ) if (va.__P && va.__H) try {
        (va.__H.__h.forEach(Fa), va.__H.__h.forEach(ra), va.__H.__h = []);
      } catch (Sa) {
        (va.__H.__h = [], zd.__e(Sa, va.__v));
      }
    }
    function db(va) {
      var Sa, $a = function () {
        clearTimeout(ub);
        Bv && cancelAnimationFrame(Sa);
        setTimeout(va);
      }, ub = setTimeout($a, 35);
      Bv && (Sa = requestAnimationFrame($a));
    }
    function Fa(va) {
      var Sa = sc, $a = va.__c;
      "function" == typeof $a && (va.__c = void 0, $a());
      sc = Sa;
    }
    function ra(va) {
      var Sa = sc;
      va.__c = va.__();
      sc = Sa;
    }
    function La(va, Sa) {
      for (var $a in Sa) va[$a] = Sa[$a];
      return va;
    }
    function ta(va, Sa) {
      for (var $a in va) if ("__source" !== $a && !(($a in Sa))) return !0;
      for (var ub in Sa) if ("__source" !== ub && va[ub] !== Sa[ub]) return !0;
      return !1;
    }
    function Na(va, Sa) {
      this.props = va;
      this.context = Sa;
    }
    function gb(va, Sa, $a) {
      return (va && (va.__c && va.__c.__H && (va.__c.__H.__.forEach(function (ub) {
        "function" == typeof ub.__c && ub.__c();
      }), va.__c.__H = null), null != (va = La({}, va)).__c && (va.__c.__P === $a && (va.__c.__P = Sa), va.__c.__e = !0, va.__c = null), va.__k = va.__k && va.__k.map(function (ub) {
        return gb(ub, Sa, $a);
      })), va);
    }
    function jb(va, Sa, $a) {
      return (va && $a && (va.__v = null, va.__k = va.__k && va.__k.map(function (ub) {
        return jb(ub, Sa, $a);
      }), va.__c && va.__c.__P === Sa && (va.__e && $a.appendChild(va.__e), va.__c.__e = !0, va.__c.__P = $a)), va);
    }
    function rb() {
      this.__u = 0;
      this.__b = this.o = null;
    }
    function nb(va) {
      var Sa = va.__.__c;
      return Sa && Sa.__a && Sa.__a(va);
    }
    function bb() {
      this.l = this.i = null;
    }
    function xb() {}
    function Ya() {
      return this.cancelBubble;
    }
    function wb() {
      return this.defaultPrevented;
    }
    r(z.exports, "Picker", function () {
      return Da;
    });
    r(z.exports, "Emoji", function () {
      return zb;
    });
    r(z.exports, "FrequentlyUsed", function () {
      return jf;
    });
    r(z.exports, "SafeFlags", function () {
      return eb;
    });
    r(z.exports, "SearchIndex", function () {
      return Ra;
    });
    r(z.exports, "Store", function () {
      return sb;
    });
    r(z.exports, "init", function () {
      return ca;
    });
    r(z.exports, "Data", function () {
      return Pc;
    });
    r(z.exports, "I18n", function () {
      return Le;
    });
    r(z.exports, "getEmojiDataFromNative", function () {
      return Oa;
    });
    var Hb, fb = {}, Ta = [], hb = /acit|ex(?:s|g|n|p|$)|rph|grid|ows|mnc|ntw|ine[ch]|zoo|^ord|itera/i, Eb = Array.isArray;
    var Pb = Ta.slice;
    var mc = {
      __e: function (va, Sa, $a, ub) {
        for (var Nb, nc, Tc; Sa = Sa.__; ) if ((Nb = Sa.__c) && !Nb.__) try {
          if (((nc = Nb.constructor) && null != nc.getDerivedStateFromError && (Nb.setState(nc.getDerivedStateFromError(va)), Tc = Nb.__d), null != Nb.componentDidCatch && (Nb.componentDidCatch(va, ub || ({})), Tc = Nb.__d), Tc)) return Nb.__E = Nb;
        } catch (Ed) {
          va = Ed;
        }
        throw va;
      }
    };
    var fd = 0;
    l.prototype.setState = function (va, Sa) {
      var $a = null != this.__s && this.__s != this.state ? this.__s : this.__s = f({}, this.state);
      "function" == typeof va && (va = va(f({}, $a), this.props));
      va && f($a, va);
      null != va && this.__v && (Sa && this._sb.push(Sa), y(this));
    };
    l.prototype.forceUpdate = function (va) {
      this.__v && (this.__e = !0, va && this.__h.push(va), y(this));
    };
    l.prototype.render = h;
    var Oc = [];
    var tc = "function" == typeof Promise ? Promise.prototype.then.bind(Promise.resolve()) : setTimeout;
    var pc = function (va, Sa) {
      return va.__v.__b - Sa.__v.__b;
    };
    A.__r = 0;
    var Gc = /(PointerCapture)$|Capture$/i;
    var ya = 0;
    var Ua = G(!1);
    var ib = G(!0);
    var Ga = 0, sb = {
      set: function (va, Sa) {
        try {
          window.localStorage[`emoji-mart.${va}`] = JSON.stringify(Sa);
        } catch ($a) {}
      },
      get: function (va) {
        try {
          let Sa = window.localStorage[`emoji-mart.${va}`];
          if (Sa) return JSON.parse(Sa);
        } catch (Sa) {}
      }
    }, Zb = new Map(), vc = [{
      v: 15,
      emoji: "\ud83e\udee8"
    }, {
      v: 14,
      emoji: "\ud83e\udee0"
    }, {
      v: 13.1,
      emoji: "\ud83d\ude36‍\ud83c\udf2b️"
    }, {
      v: 13,
      emoji: "\ud83e\udd78"
    }, {
      v: 12.1,
      emoji: "\ud83e\uddd1‍\ud83e\uddb0"
    }, {
      v: 12,
      emoji: "\ud83e\udd71"
    }, {
      v: 11,
      emoji: "\ud83e\udd70"
    }, {
      v: 5,
      emoji: "\ud83e\udd29"
    }, {
      v: 4,
      emoji: "\ud83d\udc71‍♀️"
    }, {
      v: 3,
      emoji: "\ud83e\udd23"
    }, {
      v: 2,
      emoji: "\ud83d\udc4b\ud83c\udffb"
    }, {
      v: 1,
      emoji: "\ud83d\ude43"
    }], sd = (() => {
      var va = null;
      try {
        navigator.userAgent.includes("jsdom") || (va = document.createElement("canvas").getContext("2d", {
          willReadFrequently: !0
        }));
      } catch {}
      if (!va) return () => !1;
      va.font = "12px Arial, Sans-Serif";
      va.textBaseline = "top";
      va.canvas.width = 40;
      va.canvas.height = 25;
      return Sa => {
        va.clearRect(0, 0, 40, 25);
        va.fillStyle = "#FF0000";
        va.fillText(Sa, 0, 22);
        va.fillStyle = "#0000FF";
        va.fillText(Sa, 20, 22);
        for (var $a = va.getImageData(0, 0, 20, 25).data, ub = $a.length, Nb = 0; Nb < ub && !$a[Nb + 3]; Nb += 4) ;
        if (Nb >= ub) return !1;
        ub = va.getImageData(20 + Nb / 4 % 20, Math.floor(Nb / 4 / 20), 1, 1).data;
        return $a[Nb] !== ub[0] || $a[Nb + 2] !== ub[2] || va.measureText(Sa).width >= 20 ? !1 : !0;
      };
    })(), Bc = {
      latestVersion: function () {
        for (let {v: va, emoji: Sa} of vc) if (X(Sa)) return va;
      },
      noCountryFlags: function () {
        return X("\ud83c\udde8\ud83c\udde6") ? !1 : !0;
      }
    }, Kd = ("+1 grinning kissing_heart heart_eyes laughing stuck_out_tongue_winking_eye sweat_smile joy scream disappointed unamused weary sob sunglasses heart").split(" "), Md = null, jf = {
      add: function (va) {
        Md || (Md = (0, sb).get("frequently") || ({}));
        if (va = va.id || va) (Md[va] || (Md[va] = 0), Md[va] += 1, (0, sb).set("last", va), (0, sb).set("frequently", Md));
      },
      get: function ({maxFrequentRows: va, perLine: Sa}) {
        if (!va) return [];
        Md || (Md = (0, sb).get("frequently"));
        var $a = [];
        if (!Md) {
          Md = {};
          for (var ub in Kd.slice(0, Sa)) {
            var Nb = Kd[ub];
            Md[Nb] = Sa - ub;
            $a.push(Nb);
          }
          return $a;
        }
        Sa *= va;
        ub = (0, sb).get("last");
        for (var nc in Md) $a.push(nc);
        $a.sort((Tc, Ed) => {
          var le = Md[Ed], Td = Md[Tc];
          return le == Td ? Tc.localeCompare(Ed) : le - Td;
        });
        if ($a.length > Sa) {
          nc = $a.slice(Sa);
          $a = $a.slice(0, Sa);
          for (Nb of nc) Nb != ub && delete Md[Nb];
          ub && $a.indexOf(ub) == -1 && (delete Md[$a[$a.length - 1]], $a.splice(-1, 1, ub));
          (0, sb).set("frequently", Md);
        }
        return $a;
      },
      DEFAULTS: Kd
    }, uf = {
      autoFocus: {
        value: !1
      },
      dynamicWidth: {
        value: !0
      },
      emojiButtonColors: {
        value: ["rgb(var(--gray-2))"]
      },
      emojiButtonRadius: {
        value: "6px"
      },
      emojiButtonSize: {
        value: 30
      },
      emojiSize: {
        value: 22
      },
      emojiVersion: {
        value: 15,
        choices: [1, 2, 3, 4, 5, 11, 12, 12.1, 13, 13.1, 14, 15]
      },
      exceptEmojis: {
        value: []
      },
      icons: {
        value: "auto",
        choices: ["auto", "outline", "solid"]
      },
      locale: {
        deprecated: !0,
        value: "en",
        choices: ["en"]
      },
      maxFrequentRows: {
        value: 4
      },
      navPosition: {
        value: "top",
        choices: ["top", "bottom", "none"]
      },
      noCountryFlags: {
        value: !1
      },
      noResultsEmoji: {
        value: null
      },
      perLine: {
        value: 8
      },
      previewEmoji: {
        value: null
      },
      previewPosition: {
        value: "bottom",
        choices: ["top", "bottom", "none"]
      },
      searchPosition: {
        value: "sticky",
        choices: ["sticky", "static", "none"]
      },
      set: {
        value: "native",
        choices: ["native", "apple", "facebook", "google", "twitter"]
      },
      skin: {
        value: null,
        choices: [1, 2, 3, 4, 5, 6],
        transform: va => va == null || va === "" ? null : Number(va)
      },
      defaultSkintone: {
        value: null
      },
      skinTonePosition: {
        value: "preview",
        choices: ["preview", "search", "none"]
      },
      theme: {
        value: "light",
        choices: ["light", "dark"]
      },
      categories: null,
      categoryIcons: null,
      custom: null,
      data: null,
      i18n: null,
      getImageURL: null,
      getSpritesheetURL: null,
      onAddCustomEmoji: null,
      onClickOutside: null,
      onEmojiSelect: null,
      onSkinToneChange: null,
      onSkintoneChanged: null,
      stickySearch: {
        deprecated: !0,
        value: !0
      }
    }, Le = null, Pc = null, yh = {}, Ne = null, vf = null, hh = !1, qa = {
      rtl: !1,
      search: "Search emoji",
      search_no_results_1: "Oh no!",
      search_no_results_2: "That emoji couldn’t be found",
      pick: "Pick an emoji…",
      add_custom: "Add custom emoji",
      categories: {
        activity: "Activity",
        custom: "Custom",
        flags: "Flags",
        foods: "Food \x26 Drink",
        frequent: "Frequently used",
        nature: "Animals \x26 Nature",
        objects: "Objects",
        people: "Smileys \x26 People",
        places: "Travel \x26 Places",
        search: "Search Results",
        symbols: "Symbols"
      },
      skins: {
        choose: "Default skintone",
        1: "Default",
        2: "Light",
        3: "Medium-Light",
        4: "Medium",
        5: "Medium-Dark",
        6: "Dark"
      }
    }, Ka = null, Ra = {
      search: async function (va, {maxResults: Sa, caller: $a} = {}) {
        if (!va || !va.trim().length) return null;
        Sa || (Sa = 90);
        await ca(null, {
          caller: $a || "SearchIndex.search"
        });
        $a = va.trim();
        var ub = $a.length <= 3;
        va = ja(va);
        if (!ub) return la(va, Sa);
        $a = ja(":" + $a);
        var {results: Nb, scores: nc} = va, {results: Tc, scores: Ed} = $a;
        va = new Map();
        $a = {};
        for (le of Tc) (va.set(le.id, le), $a[le.id] = Ed[le.id]);
        for (let Td of Nb) va.has(Td.id) || (va.set(Td.id, Td), $a[Td.id] = nc[Td.id] + 1E3);
        var le = {
          results: Array.from(va.values()),
          scores: $a
        };
        return la(le, Sa);
      },
      get: function (va) {
        return va.id ? va : (0, Pc).emojis[va] || (0, Pc).emojis[(0, Pc).aliases[va]] || (0, Pc).emojis[(0, Pc).natives[va]];
      },
      reset: function () {
        Ka = null;
      },
      SHORTCODES_REGEX: /^(?::([^:]+):)(?::skin-tone-(\d):)?$/
    }, eb = ("checkered_flag crossed_flags pirate_flag rainbow-flag transgender_flag triangular_flag_on_post waving_black_flag waving_white_flag").split(" "), Jb = {
      frequent: {
        outline: aa("svg", {
          width: "20",
          height: "20",
          viewBox: "0 0 20 20",
          fill: "none",
          xmlns: "http://www.w3.org/2000/svg",
          children: [aa("title", {
            children: "Frequent"
          }), aa("path", {
            d: "M10 2C8.41775 2 6.87103 2.46919 5.55544 3.34824C4.23985 4.22729 3.21447 5.47672 2.60897 6.93853C2.00347 8.40034 1.84504 10.0089 2.15372 11.5607C2.4624 13.1126 3.22433 14.538 4.34315 15.6569C5.46197 16.7757 6.88743 17.5376 8.43928 17.8463C9.99113 18.155 11.5997 17.9965 13.0615 17.391C14.5233 16.7855 15.7727 15.7602 16.6518 14.4446C17.5308 13.129 18 11.5823 18 10C17.9937 7.88022 17.1488 5.84906 15.6499 4.35014C14.1509 2.85122 12.1198 2.00633 10 2ZM10 16C8.81332 16 7.65328 15.6481 6.66658 14.9888C5.67989 14.3295 4.91085 13.3925 4.45673 12.2961C4.0026 11.1997 3.88378 9.99334 4.11529 8.82946C4.3468 7.66557 4.91825 6.59647 5.75736 5.75736C6.59648 4.91824 7.66558 4.3468 8.82946 4.11529C9.99335 3.88378 11.1997 4.0026 12.2961 4.45672C13.3925 4.91085 14.3295 5.67988 14.9888 6.66658C15.6481 7.65327 16 8.81331 16 10C15.9953 11.5898 15.3616 13.1132 14.2374 14.2374C13.1132 15.3616 11.5898 15.9953 10 16Z",
            fill: "currentColor"
          }), aa("path", {
            d: "M13.5 9H11V6.5C11 6.23478 10.8946 5.98043 10.7071 5.79289C10.5196 5.60536 10.2652 5.5 10 5.5C9.73478 5.5 9.48043 5.60536 9.29289 5.79289C9.10536 5.98043 9 6.23478 9 6.5V10C9 10.2652 9.10536 10.5196 9.29289 10.7071C9.48043 10.8946 9.73478 11 10 11H13.5C13.7652 11 14.0196 10.8946 14.2071 10.7071C14.3946 10.5196 14.5 10.2652 14.5 10C14.5 9.73478 14.3946 9.48043 14.2071 9.29289C14.0196 9.10536 13.7652 9 13.5 9Z",
            fill: "currentColor"
          })]
        })
      },
      people: {
        outline: aa("svg", {
          width: "20",
          height: "20",
          viewBox: "0 0 20 20",
          fill: "none",
          xmlns: "http://www.w3.org/2000/svg",
          children: [aa("title", {
            children: "People"
          }), aa("path", {
            d: "M10 2C5.6 2 2 5.6 2 10C2 14.4 5.6 18 10 18C14.4 18 18 14.4 18 10C18 5.6 14.4 2 10 2ZM10 16C6.7 16 4 13.3 4 10C4 6.7 6.7 4 10 4C13.3 4 16 6.7 16 10C16 13.3 13.3 16 10 16Z",
            fill: "currentColor"
          }), aa("path", {
            d: "M8 9C8.55228 9 9 8.55228 9 8C9 7.44772 8.55228 7 8 7C7.44772 7 7 7.44772 7 8C7 8.55228 7.44772 9 8 9Z",
            fill: "currentColor"
          }), aa("path", {
            d: "M12 9C12.5523 9 13 8.55228 13 8C13 7.44772 12.5523 7 12 7C11.4477 7 11 7.44772 11 8C11 8.55228 11.4477 9 12 9Z",
            fill: "currentColor"
          }), aa("path", {
            d: "M10 14C11.7 14 13 12.7 13 11H7C7 12.7 8.3 14 10 14Z",
            fill: "currentColor"
          })]
        })
      },
      nature: {
        outline: aa("svg", {
          xmlns: "http://www.w3.org/2000/svg",
          width: "20",
          height: "20",
          viewBox: "0 0 20 20",
          fill: "currentColor",
          children: [aa("title", {
            children: "Nature"
          }), aa("path", {
            d: "M16.9 2C16.6 2 8.5 2.8 5.3 6C2.5 8.8 3.1 12.5 4.1 14.5L2.3 16.3C1.9 16.7 1.9 17.3 2.3 17.7C2.5 17.9 2.7 18 3 18C3.3 18 3.5 17.9 3.7 17.7L5.5 15.9C6.4 16.3 7.7 16.7 9.1 16.7C10.7 16.7 12.4 16.2 14 14.7C17.4 11.3 18 3.4 18 3.1C18 2.8 17.9 2.5 17.7 2.3C17.5 2.1 17.2 2 16.9 2ZM12.6 13.3C10.7 15.2 8.4 14.8 7.1 14.4L11.4 10C11.8 9.6 11.8 9 11.4 8.6C11 8.2 10.4 8.2 10 8.6L5.6 13C5.2 11.6 4.8 9.3 6.7 7.4C8.6 5.5 13.2 4.5 15.9 4.1C15.6 6.4 14.8 11.1 12.6 13.3Z"
          })]
        })
      },
      foods: {
        outline: aa("svg", {
          width: "20",
          height: "16",
          viewBox: "0 0 20 16",
          fill: "none",
          xmlns: "http://www.w3.org/2000/svg",
          children: [aa("path", {
            d: "M16.75 7.25V6.5C16.75 3.6005 14.3995 1.25 11.5 1.25H8.5C5.6005 1.25 3.25 3.6005 3.25 6.5V7.25",
            stroke: "currentColor",
            "stroke-width": "2",
            "stroke-miterlimit": "10"
          }), aa("path", {
            d: "M16.75 7.25H3.25C2.42157 7.25 1.75 7.92155 1.75 8.75C1.75 9.57845 2.42157 10.25 3.25 10.25H9.625L11.875 12L14.125 10.25H16.75C17.5784 10.25 18.25 9.57845 18.25 8.75C18.25 7.92155 17.5784 7.25 16.75 7.25Z",
            stroke: "currentColor",
            "stroke-width": "2",
            "stroke-miterlimit": "10",
            "stroke-linecap": "square"
          }), aa("path", {
            d: "M3.07617 13C3.33696 13.8727 4.24269 14.75 5.49936 14.75H14.4994C15.6581 14.75 16.5185 13.7057 16.85 13",
            stroke: "currentColor",
            "stroke-width": "2",
            "stroke-miterlimit": "10",
            "stroke-linecap": "round"
          }), aa("circle", {
            cx: "11.5",
            cy: "4.5",
            r: "0.5",
            fill: "currentColor"
          }), aa("circle", {
            cx: "8",
            cy: "4.5",
            r: "1",
            fill: "currentColor"
          })]
        })
      },
      activity: {
        outline: aa("svg", {
          width: "20",
          height: "20",
          viewBox: "0 0 20 20",
          fill: "none",
          xmlns: "http://www.w3.org/2000/svg",
          children: [aa("title", {
            children: "Activity"
          }), aa("path", {
            d: "M15.332 5C14.0654 6.33333 13.332 8.06667 13.332 10C13.332 11.9333 14.0654 13.7333 15.332 15",
            stroke: "currentColor",
            "stroke-width": "2",
            "stroke-miterlimit": "10"
          }), aa("path", {
            d: "M4.66602 5C5.93268 6.33333 6.66602 8.06667 6.66602 10C6.66602 11.9333 5.93268 13.7333 4.66602 15",
            stroke: "currentColor",
            "stroke-width": "2",
            "stroke-miterlimit": "10"
          }), aa("path", {
            d: "M10 2.66666V17.3333",
            stroke: "currentColor",
            "stroke-width": "2",
            "stroke-miterlimit": "10"
          }), aa("path", {
            d: "M17.3327 10H2.66602",
            stroke: "currentColor",
            "stroke-width": "2",
            "stroke-miterlimit": "10"
          }), aa("path", {
            d: "M9.99935 17.3333C14.0494 17.3333 17.3327 14.0501 17.3327 9.99999C17.3327 5.9499 14.0494 2.66666 9.99935 2.66666C5.94926 2.66666 2.66602 5.9499 2.66602 9.99999C2.66602 14.0501 5.94926 17.3333 9.99935 17.3333Z",
            stroke: "currentColor",
            "stroke-width": "2",
            "stroke-miterlimit": "10",
            "stroke-linecap": "square"
          })]
        })
      },
      places: {
        outline: aa("svg", {
          width: "20",
          height: "20",
          viewBox: "0 0 20 20",
          fill: "none",
          xmlns: "http://www.w3.org/2000/svg",
          children: [aa("title", {
            children: "Places"
          }), aa("path", {
            d: "M3.87078 8.15495L6.12141 9.25462L9.01306 7.55485L6.14308 4.94556C5.93929 4.76028 5.92371 4.44509 6.10824 4.24062L6.9676 3.28838C7.12071 3.11872 7.36937 3.07447 7.57162 3.18089L12.2585 5.64714L15.621 3.67058C16.4446 3.18645 17.4661 3.57078 17.8533 4.51049C18.2082 5.37157 17.8985 6.39003 17.1457 6.83754L7.14316 12.7836C6.5305 13.1477 5.77732 13.0456 5.26202 12.5284L2.45538 9.71164C2.22473 9.48016 2.27449 9.09327 2.5562 8.92768L3.87078 8.15495Z",
            stroke: "currentColor",
            "stroke-width": "2",
            "stroke-miterlimit": "10",
            "stroke-linecap": "square",
            "stroke-linejoin": "round"
          }), aa("path", {
            d: "M4 17H16",
            stroke: "currentColor",
            "stroke-width": "2",
            "stroke-miterlimit": "10",
            "stroke-linecap": "round"
          })]
        })
      },
      objects: {
        outline: aa("svg", {
          width: "20",
          height: "20",
          viewBox: "0 0 20 20",
          fill: "none",
          xmlns: "http://www.w3.org/2000/svg",
          children: [aa("title", {
            children: "Objects"
          }), aa("path", {
            d: "M10 2C6.7 2 4 4.7 4 8C4 10.2 5.2 12.1 7 13.2V17C7 17.6 7.4 18 8 18H12C12.6 18 13 17.6 13 17V13.2C14.8 12.1 16 10.2 16 8C16 4.7 13.3 2 10 2ZM9 16V15H11V16H9ZM11.6 11.7C11.2 11.8 11 12.2 11 12.6V14H9V12.6C9 12.2 8.8 11.8 8.4 11.7C6.9 11 6 9.6 6 8C6 5.8 7.8 4 10 4C12.2 4 14 5.8 14 8C14 9.6 13.1 11 11.6 11.7Z",
            fill: "currentColor"
          })]
        })
      },
      symbols: {
        outline: aa("svg", {
          width: "20",
          height: "20",
          viewBox: "0 0 20 20",
          fill: "none",
          xmlns: "http://www.w3.org/2000/svg",
          children: [aa("title", {
            children: "Symbols"
          }), aa("path", {
            d: "M9.99887 4.24211C9.10459 3.38921 7.91219 2.9199 6.67649 2.93447C5.44078 2.94905 4.25978 3.44635 3.38587 4.32011C2.94574 4.76019 2.59677 5.28278 2.35896 5.85796C2.12115 6.43313 1.99917 7.04958 2 7.67198C2.00084 8.29438 2.12448 8.91049 2.36383 9.48502C2.60319 10.0596 2.95356 10.5812 3.39487 11.0201L9.29887 16.7821C9.4858 16.9653 9.73712 17.068 9.99887 17.068C10.2606 17.068 10.5119 16.9653 10.6989 16.7821L16.6139 11.0131C17.5083 10.1351 18.0181 8.93825 18.0312 7.68497C18.0443 6.43168 17.5598 5.22436 16.684 4.32784C15.8081 3.43131 14.6124 2.9188 13.3591 2.90273C12.1059 2.88666 10.8974 3.36834 9.99887 4.24211ZM15.2069 9.59011L9.99887 14.6691L4.79887 9.60011C4.28634 9.08731 3.99851 8.39192 3.99869 7.6669C3.99888 6.94189 4.28707 6.24664 4.79987 5.73411C5.31266 5.22158 6.00806 4.93375 6.73308 4.93393C7.45809 4.93412 8.15334 5.22231 8.66587 5.73511C8.84785 5.92444 9.00114 6.13938 9.12087 6.37311C9.21474 6.52097 9.34444 6.64273 9.49793 6.7271C9.65142 6.81146 9.82372 6.85569 9.99887 6.85569C10.174 6.85569 10.3463 6.81146 10.4998 6.7271C10.6533 6.64273 10.783 6.52097 10.8769 6.37311C11.1646 5.83907 11.6225 5.41637 12.1777 5.17203C12.733 4.92769 13.3539 4.87569 13.9421 5.02428C14.5303 5.17287 15.052 5.51355 15.4246 5.9923C15.7972 6.47104 15.9993 7.06046 15.9989 7.66711C16.0005 8.02408 15.9314 8.37785 15.7954 8.70792C15.6595 9.038 15.4595 9.33785 15.2069 9.59011Z",
            fill: "currentColor"
          })]
        })
      },
      flags: {
        outline: aa("svg", {
          width: "20",
          height: "20",
          viewBox: "0 0 20 20",
          fill: "none",
          xmlns: "http://www.w3.org/2000/svg",
          children: [aa("title", {
            children: "Flags"
          }), aa("path", {
            d: "M4.00098 2C4.60124 2.00012 5.00098 2.40009 5.00098 3H16.0107C16.7112 3.00009 17.2113 3.80042 16.9111 4.40039L15.1104 8L16.9111 11.5996C17.2113 12.1996 16.7112 12.9999 16.0107 13H5.00098V17C5.00098 17.5999 4.60124 17.9999 4.00098 18C3.40056 18 3 17.6 3 17V3C3 2.4 3.40056 2 4.00098 2ZM5.00391 11H14.4092L13.1084 8.40039C13.0083 8.10041 13.0083 7.79998 13.1084 7.5L14.4092 5H5.00391V11Z",
            fill: "currentColor"
          })]
        })
      },
      custom: aa("svg", {
        width: "22",
        height: "20",
        viewBox: "0 0 22 20",
        fill: "none",
        xmlns: "http://www.w3.org/2000/svg",
        children: [aa("title", {
          children: "Custom"
        }), aa("g", {
          "clip-path": "url(#clip0_6645_413)",
          children: aa("path", {
            d: "M13.7266 2.2373C14.0435 1.92091 14.557 1.92101 14.874 2.2373L21.7627 9.12598C22.0792 9.44289 22.0792 9.95652 21.7627 10.2734L14.874 17.1621L14.8125 17.2188C14.515 17.4608 14.0855 17.4609 13.7881 17.2188L13.7266 17.1621L11 14.4355L8.27344 17.1621L8.21191 17.2188C7.91442 17.4608 7.48494 17.4609 7.1875 17.2188L7.12598 17.1621L0.237305 10.2734C-0.0791098 9.95651 -0.0791804 9.44286 0.237305 9.12598L7.12598 2.2373C7.44294 1.92091 7.95641 1.92101 8.27344 2.2373L11 4.96387L13.7266 2.2373ZM2.77441 9.7002L7.7002 14.625L9.44434 12.8799L6.83789 10.2734C6.52148 9.95651 6.52141 9.44286 6.83789 9.12598L9.44434 6.51855L7.7002 4.77441L2.77441 9.7002Z",
            fill: "currentColor"
          })
        }), aa("defs", {
          children: aa("clipPath", {
            id: "clip0_6645_413",
            children: aa("rect", {
              width: "22",
              height: "20",
              fill: "white"
            })
          })
        })]
      })
    }, Wb = {
      loupe: aa("svg", {
        xmlns: "http://www.w3.org/2000/svg",
        width: "16",
        height: "16",
        viewBox: "0 0 16 16",
        children: [aa("title", {
          children: "Search"
        }), aa("g", {
          "clip-path": "url(#clip0_32525_17976)",
          children: aa("path", {
            d: "M7 0C10.866 0 14 3.13401 14 7C14 8.56355 13.4865 10.0067 12.6201 11.1719C12.6778 11.21 12.7324 11.2549 12.7832 11.3057L15.6943 14.2168C16.102 14.6249 16.1022 15.2864 15.6943 15.6943C15.2864 16.1022 14.6249 16.102 14.2168 15.6943L11.3057 12.7832C11.2549 12.7324 11.21 12.6778 11.1719 12.6201C10.0067 13.4865 8.56355 14 7 14C3.13401 14 0 10.866 0 7C0 3.13401 3.13401 0 7 0ZM7 2C4.23858 2 2 4.23858 2 7C2 9.76142 4.23858 12 7 12C9.76142 12 12 9.76142 12 7C12 4.23858 9.76142 2 7 2Z"
          })
        }), aa("defs", {
          children: aa("clipPath", {
            id: "clip0_32525_17976",
            children: aa("rect", {
              width: "16",
              height: "16",
              fill: "white"
            })
          })
        })]
      }),
      delete: aa("svg", {
        xmlns: "http://www.w3.org/2000/svg",
        viewBox: "0 0 20 20",
        children: [aa("title", {
          children: "Delete"
        }), aa("path", {
          d: "M10 8.586L2.929 1.515 1.515 2.929 8.586 10l-7.071 7.071 1.414 1.414L10 11.414l7.071 7.071 1.414-1.414L11.414 10l7.071-7.071-1.414-1.414L10 8.586z"
        })]
      })
    }, Ec = {
      categories: Jb,
      search: Wb
    }, be = typeof window !== "undefined" && window.HTMLElement ? window.HTMLElement : Object;
    class cf extends be {
      static get observedAttributes() {
        return Object.keys(this.Props);
      }
      constructor(va = {}) {
        super();
        this.props = va;
        if (va.parent || va.ref) {
          let Sa = null;
          va = va.parent || (Sa = va.ref && va.ref.current);
          Sa && (Sa.innerHTML = "");
          va && va.appendChild(this);
        }
      }
      update(va = {}) {
        for (let Sa in va) this.attributeChangedCallback(Sa, null, va[Sa]);
      }
      attributeChangedCallback(va, Sa, $a) {
        this.component && (Sa = da(va, {
          [va]: $a
        }, this.constructor.Props, this), this.component.componentWillReceiveProps ? this.component.componentWillReceiveProps({
          [va]: Sa
        }) : (this.component.props[va] = Sa, this.component.forceUpdate()));
      }
      disconnectedCallback() {
        this.disconnected = !0;
        this.component && this.component.unregister && this.component.unregister();
      }
    }
    var Cd = (0, cf);
    class te extends Cd {
      constructor(va, {styles: Sa} = {}) {
        super(va);
        this.setShadow();
        this.injectStyles(Sa);
      }
      setShadow() {
        this.attachShadow({
          mode: "open"
        });
      }
      injectStyles(va) {
        if (va) {
          var Sa = document.createElement("style");
          Sa.textContent = va;
          this.shadowRoot.insertBefore(Sa, this.shadowRoot.firstChild);
        }
      }
    }
    var kg = {
      fallback: "",
      id: "",
      native: "",
      shortcodes: "",
      size: {
        value: "",
        transform: va => (/\D/).test(va) ? va : `${va}px`
      },
      set: (0, uf).set,
      skin: (0, uf).skin
    }, qi = (0, cf);
    class zb extends qi {
      constructor(va) {
        super(va);
      }
      async connectedCallback() {
        var va = Z(this.props, (0, kg), this);
        va.element = this;
        va.ref = Sa => {
          this.component = Sa;
        };
        await ca();
        this.disconnected || ha(aa((0, xa), {
          ...va
        }), this);
      }
    }
    zb.Props = (0, kg);
    typeof customElements === "undefined" || customElements.get("em-emoji") || customElements.define("em-emoji", zb);
    var sc, uc, Lc, ud = [], zd = (0, mc), Ee = zd.__b, jg = zd.__r, dj = zd.diffed, Nd = zd.__c, ol = zd.unmount, bs = zd.__;
    zd.__b = function (va) {
      sc = null;
      Ee && Ee(va);
    };
    zd.__ = function (va, Sa) {
      va && Sa.__k && Sa.__k.__m && (va.__m = Sa.__k.__m);
      bs && bs(va, Sa);
    };
    zd.__r = function (va) {
      jg && jg(va);
      (va = (sc = va.__c).__H) && (uc === sc ? (va.__h = [], sc.__h = [], va.__.forEach(function (Sa) {
        Sa.__N && (Sa.__ = Sa.__N);
        Sa.u = Sa.__N = void 0;
      })) : (va.__h.forEach(Fa), va.__h.forEach(ra), va.__h = []));
      uc = sc;
    };
    zd.diffed = function (va) {
      dj && dj(va);
      (va = va.__c) && va.__H && (va.__H.__h.length && (1 !== ud.push(va) && Lc === zd.requestAnimationFrame || ((Lc = zd.requestAnimationFrame) || db)(Ma)), va.__H.__.forEach(function (Sa) {
        Sa.u && (Sa.__H = Sa.u);
        Sa.u = void 0;
      }));
      uc = sc = null;
    };
    zd.__c = function (va, Sa) {
      Sa.some(function ($a) {
        try {
          ($a.__h.forEach(Fa), $a.__h = $a.__h.filter(function (ub) {
            return !ub.__ || ra(ub);
          }));
        } catch (ub) {
          (Sa.some(function (Nb) {
            Nb.__h && (Nb.__h = []);
          }), Sa = [], zd.__e(ub, $a.__v));
        }
      });
      Nd && Nd(va, Sa);
    };
    zd.unmount = function (va) {
      ol && ol(va);
      var Sa;
      (va = va.__c) && va.__H && (va.__H.__.forEach(function ($a) {
        try {
          Fa($a);
        } catch (ub) {
          Sa = ub;
        }
      }), va.__H = void 0, Sa && zd.__e(Sa, va.__v));
    };
    var Bv = "function" == typeof requestAnimationFrame;
    0;
    (Na.prototype = new (0, l)()).isPureReactComponent = !0;
    Na.prototype.shouldComponentUpdate = function (va, Sa) {
      return ta(this.props, va) || ta(this.state, Sa);
    };
    var lm = (0, mc).__b;
    (0, mc).__b = function (va) {
      va.type && va.type.__f && va.ref && (va.props.ref = va.ref, va.ref = null);
      lm && lm(va);
    };
    "undefined" != typeof Symbol && Symbol.for && Symbol.for("react.forward_ref");
    0;
    var nu = (0, mc).__e;
    (0, mc).__e = function (va, Sa, $a, ub) {
      if (va.then) for (var Nb, nc = Sa; nc = nc.__; ) if ((Nb = nc.__c) && Nb.__c) return (null == Sa.__e && (Sa.__e = $a.__e, Sa.__k = $a.__k), Nb.__c(va, Sa));
      nu(va, Sa, $a, ub);
    };
    var $n = (0, mc).unmount;
    (0, mc).unmount = function (va) {
      var Sa = va.__c;
      Sa && Sa.__R && Sa.__R();
      Sa && 32 & va.__u && (va.type = null);
      $n && $n(va);
    };
    (rb.prototype = new (0, l)()).__c = function (va, Sa) {
      var $a = Sa.__c, ub = this;
      null == ub.o && (ub.o = []);
      ub.o.push($a);
      var Nb = nb(ub.__v), nc = !1, Tc = function () {
        nc || (nc = !0, $a.__R = null, Nb ? Nb(Ed) : Ed());
      };
      $a.__R = Tc;
      var Ed = function () {
        if (!--ub.__u) {
          if (ub.state.__a) {
            var le = ub.state.__a;
            ub.__v.__k[0] = jb(le, le.__c.__P, le.__c.__O);
          }
          for (ub.setState({
            __a: ub.__b = null
          }); le = ub.o.pop(); ) le.forceUpdate();
        }
      };
      ub.__u++ || 32 & Sa.__u || ub.setState({
        __a: ub.__b = ub.__v.__k[0]
      });
      va.then(Tc, Tc);
    };
    rb.prototype.componentWillUnmount = function () {
      this.o = [];
    };
    rb.prototype.render = function (va, Sa) {
      if (this.__b) {
        if (this.__v.__k) {
          var $a = document.createElement("div"), ub = this.__v.__k[0].__c;
          this.__v.__k[0] = gb(this.__b, $a, ub.__O = ub.__P);
        }
        this.__b = null;
      }
      $a = Sa.__a && n((0, h), null, va.fallback);
      return ($a && ($a.__u &= -33), [n((0, h), null, Sa.__a ? null : va.children), $a]);
    };
    var cs = function (va, Sa, $a) {
      if ((++$a[1] === $a[0] && va.l.delete(Sa), va.props.revealOrder && ("t" !== va.props.revealOrder[0] || !va.l.size))) for ($a = va.i; $a; ) {
        for (; $a.length > 3; ) $a.pop()();
        if ($a[1] < $a[0]) break;
        va.i = $a = $a[2];
      }
    };
    (bb.prototype = new (0, l)()).__a = function (va) {
      var Sa = this, $a = nb(Sa.__v), ub = Sa.l.get(va);
      return (ub[0]++, function (Nb) {
        var nc = function () {
          Sa.props.revealOrder ? (ub.push(Nb), cs(Sa, va, ub)) : Nb();
        };
        $a ? $a(nc) : nc();
      });
    };
    bb.prototype.render = function (va) {
      this.i = null;
      this.l = new Map();
      var Sa = J(va.children);
      va.revealOrder && "b" === va.revealOrder[0] && Sa.reverse();
      for (var $a = Sa.length; $a--; ) this.l.set(Sa[$a], this.i = [1, 0, this.i]);
      return va.children;
    };
    bb.prototype.componentDidUpdate = bb.prototype.componentDidMount = function () {
      var va = this;
      this.l.forEach(function (Sa, $a) {
        cs(va, $a, Sa);
      });
    };
    var mr = "undefined" != typeof Symbol && Symbol.for && Symbol.for("react.element") || 60103, nr = /^(?:accent|alignment|arabic|baseline|cap|clip(?!PathU)|color|dominant|fill|flood|font|glyph(?!R)|horiz|image(!S)|letter|lighting|marker(?!H|W|U)|overline|paint|pointer|shape|stop|strikethrough|stroke|text(?!L)|transform|underline|unicode|units|v|vector|vert|word|writing|x(?!C))[A-Z]/, bt = /^on(Ani|Tra|Tou|BeforeInp|Compo)/, Cv = /[A-Z0-9]/g, ct = "undefined" != typeof document;
    (0, l).prototype.isReactComponent = {};
    ["componentWillMount", "componentWillReceiveProps", "componentWillUpdate"].forEach(function (va) {
      Object.defineProperty((0, l).prototype, va, {
        configurable: !0,
        get: function () {
          return this["UNSAFE_" + va];
        },
        set: function (Sa) {
          Object.defineProperty(this, va, {
            configurable: !0,
            writable: !0,
            value: Sa
          });
        }
      });
    });
    var Nm = (0, mc).event;
    (0, mc).event = function (va) {
      return (Nm && (va = Nm(va)), va.persist = xb, va.isPropagationStopped = Ya, va.isDefaultPrevented = wb, va.nativeEvent = va);
    };
    var hp = {
      enumerable: !1,
      configurable: !0,
      get: function () {
        return this.class;
      }
    }, ou = (0, mc).vnode;
    (0, mc).vnode = function (va) {
      "string" == typeof va.type && (function (Sa) {
        var $a = Sa.props, ub = Sa.type, Nb = {}, nc = -1 === ub.indexOf("-"), Tc;
        for (Tc in $a) {
          var Ed = $a[Tc];
          if (!("value" === Tc && ("defaultValue" in $a) && null == Ed || ct && "children" === Tc && "noscript" === ub || "class" === Tc || "className" === Tc)) {
            var le = Tc.toLowerCase();
            "defaultValue" === Tc && ("value" in $a) && null == $a.value ? Tc = "value" : "download" === Tc && !0 === Ed ? Ed = "" : "translate" === le && "no" === Ed ? Ed = !1 : "o" === le[0] && "n" === le[1] ? "ondoubleclick" === le ? Tc = "ondblclick" : "onchange" !== le || "input" !== ub && "textarea" !== ub || ("undefined" != typeof Symbol && "symbol" == typeof Symbol() ? /fil|che|rad/ : /fil|che|ra/).test($a.type) ? "onfocus" === le ? Tc = "onfocusin" : "onblur" === le ? Tc = "onfocusout" : bt.test(Tc) && (Tc = le) : le = Tc = "oninput" : nc && nr.test(Tc) ? Tc = Tc.replace(Cv, "-$\x26").toLowerCase() : null === Ed && (Ed = void 0);
            "oninput" === le && Nb[Tc = le] && (Tc = "oninputCapture");
            Nb[Tc] = Ed;
          }
        }
        "select" == ub && Nb.multiple && Array.isArray(Nb.value) && (Nb.value = J($a.children).forEach(function (Td) {
          Td.props.selected = -1 != Nb.value.indexOf(Td.props.value);
        }));
        "select" == ub && null != Nb.defaultValue && (Nb.value = J($a.children).forEach(function (Td) {
          Td.props.selected = Nb.multiple ? -1 != Nb.defaultValue.indexOf(Td.props.value) : Nb.defaultValue == Td.props.value;
        }));
        $a.class && !$a.className ? (Nb.class = $a.class, Object.defineProperty(Nb, "className", hp)) : ($a.className && !$a.class || $a.class && $a.className) && (Nb.class = Nb.className = $a.className);
        Sa.props = Nb;
      })(va);
      va.$$typeof = mr;
      ou && ou(va);
    };
    var dt = (0, mc).__r;
    (0, mc).__r = function (va) {
      dt && dt(va);
    };
    var et = (0, mc).diffed;
    (0, mc).diffed = function (va) {
      et && et(va);
      var Sa = va.props, $a = va.__e;
      null != $a && "textarea" === va.type && ("value" in Sa) && Sa.value !== $a.value && ($a.value = null == Sa.value ? "" : Sa.value);
    };
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    0;
    var Dv = {
      light: "outline",
      dark: "outline"
    }, wn = (0, Na);
    class Ce extends wn {
      constructor() {
        super();
        this.categories = (0, Pc).categories.filter(va => !va.target);
        this.state = {
          categoryId: this.categories[0].id
        };
        this.buttonRefs = [];
        this.containerRef = null;
      }
      componentDidMount() {
        this.forceUpdate();
      }
      renderIcon(va) {
        var {icon: Sa} = va;
        if (Sa) {
          if (Sa.svg) return (va = "data:image/svg+xml;utf8," + encodeURIComponent(Sa.svg), aa("img", {
            src: va,
            alt: "",
            "aria-hidden": "true"
          }));
          if (Sa.src) return aa("img", {
            src: Sa.src,
            alt: "",
            "aria-hidden": "true"
          });
        }
        va = (0, Ec).categories[va.id] || (0, Ec).categories.custom;
        return va[this.props.icons === "auto" ? Dv[this.props.theme] : this.props.icons] || va;
      }
      render() {
        var va = "translateX(0)", Sa = 0, $a = this.categories.findIndex(nc => nc.id === this.state.categoryId), ub = !this.props.unfocused;
        if (this.containerRef && this.buttonRefs && this.buttonRefs.length && $a >= 0) {
          var Nb = this.buttonRefs[$a];
          Nb && (this.props.dir === "rtl" ? (va = this.containerRef.getBoundingClientRect(), Nb = Nb.getBoundingClientRect(), va = `scaleX(-1) translateX(${va.width - (Nb.left - va.left) - Nb.width}px)`) : va = `translateX(${Nb.offsetLeft}px)`, Sa = 1);
        }
        return aa("nav", {
          id: "nav",
          class: "padding",
          "data-position": this.props.position,
          dir: this.props.dir,
          children: aa("div", {
            class: "flex relative",
            ref: nc => {
              this.containerRef = nc;
            },
            style: {
              justifyContent: "space-between",
              gap: this.categories.length >= 10 ? "1.5px" : "5.2px"
            },
            children: [this.categories.map((nc, Tc) => {
              var Ed = nc.name || (0, Le).categories[nc.id];
              return aa("button", {
                "aria-label": Ed,
                "data-selected": $a === Tc || void 0,
                "data-disabled": !ub || void 0,
                title: Ed,
                type: "button",
                class: "flex flex-auto flex-center",
                ref: le => {
                  this.buttonRefs[Tc] = le;
                },
                onMouseDown: le => {
                  le.preventDefault();
                },
                onClick: () => {
                  if (ub) this.props.onClick({
                    category: nc,
                    i: Tc
                  });
                },
                children: this.renderIcon(nc)
              });
            }), aa("div", {
              class: "icon-background",
              style: {
                opacity: Sa,
                transform: va
              }
            })]
          })
        });
      }
    }
    var De = (0, Na);
    class wf extends De {
      shouldComponentUpdate(va) {
        for (let Sa in va) if (Sa != "children" && va[Sa] !== this.props[Sa]) return !0;
        return !1;
      }
      render() {
        return this.props.children;
      }
    }
    var Aq = (0, l);
    class mb extends Aq {
      constructor(va) {
        super();
        this.handleClickOutside = ub => {
          var {element: Nb} = this.props;
          if (ub.target !== Nb && (this.state.showSkins && this.closeSkins(), this.props.onClickOutside)) this.props.onClickOutside(ub);
        };
        this.handleBaseClick = ub => {
          this.state.showSkins && !ub.target.closest(".menu") && (ub.preventDefault(), ub.stopImmediatePropagation(), this.closeSkins());
        };
        this.handleBaseKeydown = ub => {
          this.state.showSkins && ub.key === "Escape" && (ub.preventDefault(), ub.stopImmediatePropagation(), this.closeSkins());
        };
        this.handleSearchClick = () => {
          this.getEmojiByPos(this.state.pos) && this.setState({
            pos: [-1, -1]
          });
        };
        this.handleSearchInput = async () => {
          var ub = this.refs.searchInput.current;
          if (ub) {
            var {value: Nb} = ub;
            Nb = await (0, Ra).search(Nb);
            var nc = () => {
              this.refs.scroll.current && (this.refs.scroll.current.scrollTop = 0);
            };
            if (!Nb) return this.setState({
              searchResults: Nb,
              pos: [-1, -1]
            }, nc);
            ub = ub.selectionStart === ub.value.length ? [0, 0] : [-1, -1];
            var Tc = [];
            Tc.setsize = Nb.length;
            var Ed = null;
            for (let le of Nb) (Tc.length && Ed.length !== this.getPerLine() || (Ed = [], Ed.__categoryId = "search", Ed.__index = Tc.length, Tc.push(Ed)), Ed.push(le));
            this.ignoreMouse();
            this.setState({
              searchResults: Tc,
              pos: ub
            }, nc);
          }
        };
        this.handleSearchKeyDown = ub => {
          var Nb = ub.currentTarget;
          ub.stopImmediatePropagation();
          switch (ub.key) {
            case "ArrowLeft":
              this.navigate({
                e: ub,
                input: Nb,
                left: !0
              });
              break;
            case "ArrowRight":
              this.navigate({
                e: ub,
                input: Nb,
                right: !0
              });
              break;
            case "ArrowUp":
              this.navigate({
                e: ub,
                input: Nb,
                up: !0
              });
              break;
            case "ArrowDown":
              this.navigate({
                e: ub,
                input: Nb,
                down: !0
              });
              break;
            case "Enter":
              ub.preventDefault();
              this.handleEmojiClick({
                e: ub,
                pos: this.state.pos
              });
              break;
            case "Escape":
              (ub.preventDefault(), this.state.searchResults ? this.clearSearch() : this.unfocusSearch());
          }
        };
        this.clearSearch = () => {
          var ub = this.refs.searchInput.current;
          ub && (ub.value = "", ub.focus(), this.handleSearchInput());
        };
        this.handleCategoryClick = ({category: ub, i: Nb}) => {
          this.scrollTo(Nb === 0 ? {
            row: -1
          } : {
            categoryId: ub.id
          });
        };
        this.openSkins = ub => {
          ({currentTarget: ub} = ub);
          ub = ub.getBoundingClientRect();
          this.setState({
            showSkins: ub
          }, async () => {
            await ua(2);
            var Nb = this.refs.menu.current;
            Nb && (Nb.classList.remove("hidden"), this.refs.skinToneRadio.current.focus(), this.base.addEventListener("click", this.handleBaseClick, !0), this.base.addEventListener("keydown", this.handleBaseKeydown, !0));
          });
        };
        this.observers = [];
        var Sa, $a;
        this.state = {
          pos: [-1, -1],
          perLine: va.perLine,
          visibleRows: {
            0: !0
          },
          showSkinOverlay: (va && (($a = (Sa = va.skin) != null ? Sa : va.defaultSkintone) != null ? $a : null)) == null,
          ...this.getInitialState(va)
        };
      }
      normalizeSkin(va) {
        if (va == null) return null;
        va = Number(va);
        return !Number.isFinite(va) || va < 1 || va > 6 ? 1 : va;
      }
      getInitialState(va = this.props) {
        var Sa, $a, ub = ($a = (Sa = va.skin) != null ? Sa : va.defaultSkintone) != null ? $a : null;
        return {
          skin: this.normalizeSkin(ub),
          theme: (va == null ? void 0 : va.theme) === "dark" ? "dark" : "light"
        };
      }
      getEffectiveSkin() {
        var va, Sa, $a, ub, Nb = (ub = ($a = (va = this.state) == null ? void 0 : va.tempSkin) != null ? $a : this.props.skin) != null ? ub : (Sa = this.state) == null ? void 0 : Sa.skin, nc;
        return (nc = this.normalizeSkin(Nb)) != null ? nc : 1;
      }
      componentWillMount() {
        this.dir = (0, Le).rtl ? "rtl" : "ltr";
        this.refs = {
          menu: q(),
          navigation: q(),
          scroll: q(),
          search: q(),
          searchInput: q(),
          skinToneButton: q(),
          skinToneRadio: q()
        };
        this.initGrid();
        this.props.stickySearch === !1 && this.props.searchPosition === "sticky" && (console.warn("[EmojiMart] Deprecation warning: `stickySearch` has been renamed `searchPosition`."), this.props.searchPosition = "static");
      }
      componentDidMount() {
        this.register();
        this.shadowRoot = this.base.parentNode;
        if (this.props.autoFocus) {
          let {searchInput: va} = this.refs;
          va.current && va.current.focus();
        }
      }
      componentWillReceiveProps(va) {
        this.nextState || (this.nextState = {});
        for (let Sa in va) this.nextState[Sa] = va[Sa];
        clearTimeout(this.nextStateTimer);
        this.nextStateTimer = setTimeout(() => {
          var Sa = !1;
          for (var $a in this.nextState) if ((this.props[$a] = this.nextState[$a], $a === "custom" || $a === "categories")) Sa = !0;
          delete this.nextState;
          $a = this.getInitialState();
          if (Sa) return this.reset($a);
          this.setState($a);
        });
      }
      componentWillUnmount() {
        this.unregister();
      }
      async reset(va = {}) {
        await ca(this.props);
        this.initGrid();
        this.unobserve();
        this.setState(va, () => {
          this.observeCategories();
          this.observeRows();
        });
      }
      register() {
        document.addEventListener("click", this.handleClickOutside);
        this.observe();
      }
      unregister() {
        document.removeEventListener("click", this.handleClickOutside);
        this.unobserve();
      }
      observe() {
        this.observeCategories();
        this.observeRows();
      }
      unobserve({except: va = []} = {}) {
        Array.isArray(va) || (va = [va]);
        for (let Sa of this.observers) va.includes(Sa) || Sa.disconnect();
        this.observers = [].concat(va);
      }
      initGrid() {
        var {categories: va} = (0, Pc);
        this.refs.categories = new Map();
        var Sa = (0, Pc).categories.map($a => $a.id).join(",");
        this.navKey && this.navKey !== Sa && this.refs.scroll.current && (this.refs.scroll.current.scrollTop = 0);
        this.navKey = Sa;
        this.grid = [];
        this.grid.setsize = 0;
        Sa = ($a, ub) => {
          var Nb = [];
          Nb.__categoryId = ub.id;
          Nb.__index = $a.length;
          this.grid.push(Nb);
          ub = this.grid.length - 1;
          var nc = ub % 10 ? {} : q();
          nc.index = ub;
          nc.posinset = this.grid.setsize + 1;
          $a.push(nc);
          return Nb;
        };
        for (let $a of va) {
          va = [];
          let ub = Sa(va, $a);
          for (let Nb of $a.emojis) (ub.length === this.getPerLine() && (ub = Sa(va, $a)), this.grid.setsize += 1, ub.push(Nb));
          this.refs.categories.set($a.id, {
            root: q(),
            rows: va
          });
        }
      }
      initTheme(va) {
        return va || "light";
      }
      getPerLine() {
        return this.state.perLine || this.props.perLine;
      }
      getEmojiByPos([va, Sa]) {
        var $a;
        if (va = ($a = (this.state.searchResults || this.grid)[va]) == null ? void 0 : $a[Sa]) return (0, Ra).get(va);
      }
      observeCategories() {
        var va = this.refs.navigation.current;
        if (va) {
          var Sa = new Map(), $a = new IntersectionObserver(ub => {
            for (let Nb of ub) Sa.set(Nb.target.dataset.id, Nb.intersectionRatio);
            ub = [...Sa];
            for (let [Nb, nc] of ub) if (nc) {
              Nb !== va.state.categoryId && va.setState({
                categoryId: Nb
              });
              break;
            }
          }, {
            root: this.refs.scroll.current,
            threshold: [0, 1]
          });
          for (let {root: ub} of this.refs.categories.values()) $a.observe(ub.current);
          this.observers.push($a);
        }
      }
      observeRows() {
        var va = {
          ...this.state.visibleRows
        }, Sa = new IntersectionObserver($a => {
          for (let ub of $a) ($a = parseInt(ub.target.dataset.index), ub.isIntersecting ? va[$a] = !0 : delete va[$a]);
          this.setState({
            visibleRows: va
          });
        }, {
          root: this.refs.scroll.current,
          rootMargin: `${this.props.emojiButtonSize * 15}px 0px ${this.props.emojiButtonSize * 10}px 0px`
        });
        for (let {rows: $a} of this.refs.categories.values()) for (let ub of $a) ub.current && Sa.observe(ub.current);
        this.observers.push(Sa);
      }
      preventDefault(va) {
        va.preventDefault();
      }
      unfocusSearch() {
        var va = this.refs.searchInput.current;
        va && va.blur();
      }
      navigate({e: va, input: Sa, left: $a, right: ub, up: Nb, down: nc}) {
        var Tc = this.state.searchResults || this.grid;
        if (Tc.length) {
          var [Ed, le] = this.state.pos, Td = (() => {
            if (Ed === 0 && le === 0 && !va.repeat && ($a || Nb)) return null;
            if (Ed === -1) return va.repeat || !ub && !nc || Sa.selectionStart !== Sa.value.length ? null : [0, 0];
            if ($a || ub) {
              var bg = Tc[Ed];
              let nd = $a ? -1 : 1;
              le += nd;
              if (!bg[le]) {
                Ed += nd;
                bg = Tc[Ed];
                if (!bg) return (Ed = $a ? 0 : Tc.length - 1, le = $a ? 0 : Tc[Ed].length - 1, [Ed, le]);
                le = $a ? bg.length - 1 : 0;
              }
              return [Ed, le];
            }
            if (Nb || nc) {
              Ed += Nb ? -1 : 1;
              bg = Tc[Ed];
              if (!bg) return (Ed = Nb ? 0 : Tc.length - 1, le = Nb ? 0 : Tc[Ed].length - 1, [Ed, le]);
              bg[le] || (le = bg.length - 1);
              return [Ed, le];
            }
          })();
          Td ? (va.preventDefault(), this.setState({
            pos: Td,
            keyboard: !0
          }, () => {
            this.scrollTo({
              row: Td[0]
            });
          })) : this.state.pos[0] > -1 && this.setState({
            pos: [-1, -1]
          });
        }
      }
      scrollTo({categoryId: va, row: Sa}) {
        var $a = this.state.searchResults || this.grid;
        if ($a.length) {
          var ub = this.refs.scroll.current, Nb = ub.getBoundingClientRect(), nc = 0;
          Sa >= 0 && (va = $a[Sa].__categoryId);
          va && (nc = (this.refs[va] || this.refs.categories.get(va).root).current.getBoundingClientRect().top - (Nb.top - ub.scrollTop) + 1);
          if (Sa >= 0) if (Sa) if ((va = nc + $a[Sa].__index * this.props.emojiButtonSize, Sa = va + this.props.emojiButtonSize + this.props.emojiButtonSize * .88, va < ub.scrollTop)) nc = va; else if (Sa > ub.scrollTop + Nb.height) nc = Sa - Nb.height; else return; else nc = 0;
          this.ignoreMouse();
          ub.scrollTop = nc;
        }
      }
      ignoreMouse() {
        this.mouseIsIgnored = !0;
        clearTimeout(this.ignoreMouseTimer);
        this.ignoreMouseTimer = setTimeout(() => {
          delete this.mouseIsIgnored;
        }, 100);
      }
      handleEmojiOver(va) {
        this.mouseIsIgnored || (this.state.showSkinOverlay && this.setState({
          showSkinOverlay: !1
        }), this.setState({
          pos: va || [-1, -1],
          keyboard: !1
        }));
      }
      handleEmojiClick({e: va, emoji: Sa, pos: $a}) {
        this.props.onEmojiSelect && (!Sa && $a && (Sa = this.getEmojiByPos($a)), Sa && (Sa = ma(Sa, {
          skinIndex: this.getEffectiveSkin() - 1
        }), this.props.maxFrequentRows && (0, jf).add(Sa, this.props), this.props.onEmojiSelect(Sa, va)));
      }
      closeSkins() {
        this.state.showSkins && (this.setState({
          showSkins: null,
          tempSkin: null
        }), this.base.removeEventListener("click", this.handleBaseClick), this.base.removeEventListener("keydown", this.handleBaseKeydown));
      }
      handleSkinMouseOver(va) {
        this.setState({
          tempSkin: va
        });
      }
      handleSkinClick(va) {
        this.ignoreMouse();
        this.closeSkins();
        this.setState({
          tempSkin: null,
          showSkinOverlay: !1
        });
        if (typeof this.props.onSkinToneChange === "function") this.props.onSkinToneChange(va);
        if (typeof this.props.onSkintoneChanged === "function") this.props.onSkintoneChanged(va);
      }
      renderNav() {
        return aa((0, Ce), {
          ref: this.refs.navigation,
          icons: this.props.icons,
          theme: this.state.theme,
          dir: this.dir,
          unfocused: !!this.state.searchResults,
          position: this.props.navPosition,
          onClick: this.handleCategoryClick
        }, this.navKey);
      }
      renderPreview() {
        var va = this.getEmojiByPos(this.state.pos), Sa = this.state.searchResults && !this.state.searchResults.length, $a = this.state.showSkinOverlay, ub, Nb, nc = (Nb = this.normalizeSkin((ub = this.props.skin) != null ? ub : this.state.skin)) != null ? Nb : 1, Tc, Ed, le, Td;
        return aa("div", {
          id: "preview",
          dir: this.dir,
          "data-position": this.props.previewPosition,
          children: aa("div", {
            class: "flex flex-middle",
            style: {
              width: "100%"
            },
            children: [!$a && aa("div", {
              class: "preview-emoji",
              style: {
                minWidth: 0
              },
              children: [aa("div", {
                class: "flex flex-auto flex-middle flex-center",
                style: {
                  display: va ? "flex" : "none",
                  height: this.props.emojiButtonSize,
                  fontSize: this.props.emojiButtonSize
                },
                children: va && aa((0, xa), {
                  emoji: va,
                  set: this.props.set,
                  size: this.props.emojiButtonSize,
                  skin: this.getEffectiveSkin(),
                  spritesheet: !0,
                  getSpritesheetURL: this.props.getSpritesheetURL
                })
              }), va || Sa || $a ? aa("div", {
                class: `padding-${this.dir[2]} align-${this.dir[0]} preview-title-container`,
                style: {
                  minWidth: 0
                },
                children: [aa("div", {
                  class: "preview-title ellipsis",
                  children: va ? va.name : (0, Le).search_no_results_1
                }), aa("div", {
                  class: "preview-subtitle ellipsis color-c",
                  children: va ? (va == null ? void 0 : (Tc = va.skins) == null ? void 0 : (Ed = Tc[0]) == null ? void 0 : Ed.shortcode) || (va == null ? void 0 : (le = va.skins) == null ? void 0 : (Td = le[0]) == null ? void 0 : Td.shortcodes) || `:${va.id}:` : (0, Le).search_no_results_2
                })]
              }) : aa("div", {
                class: "preview-placeholder",
                children: this.props.onAddCustomEmoji ? aa("button", {
                  type: "button",
                  class: "add-emoji-button",
                  onClick: this.props.onAddCustomEmoji,
                  children: (0, Le).add_emoji || "Add emoji"
                }) : void 0
              })]
            }), $a ? aa("div", {
              class: "skinbar",
              children: [aa("div", {
                class: "skinbar-left",
                children: (0, Le).skins.choose
              }), aa("div", {
                class: "skinbar-right flex",
                children: [...Array(6).keys()].map(bg => {
                  var nd = bg + 1;
                  return aa("button", {
                    type: "button",
                    class: `skin-swatch ${nc === nd ? "selected" : ""}`,
                    onClick: () => this.handleSkinClick(nd),
                    children: aa((0, xa), {
                      set: this.props.set,
                      id: "raised_hand",
                      size: "18px",
                      skin: nd
                    })
                  });
                })
              })]
            }) : this.renderSkinToneButton()]
          })
        });
      }
      renderEmojiButton(va, {pos: Sa, isFirstSearchResult: $a}) {
        var ub = this.props.emojiButtonSize, Nb = this.getEffectiveSkin(), nc = (va.skins[Nb - 1] || va.skins[0]).native, Tc = Aa(this.state.pos, Sa), Ed = Sa.concat(va.id).join("");
        return aa((0, wf), {
          selected: Tc,
          skin: Nb,
          size: ub,
          children: aa("button", {
            "aria-label": nc,
            "data-selected": Tc ? "true" : void 0,
            "data-keyboard": this.state.keyboard,
            title: this.props.previewPosition === "none" ? va.name : void 0,
            type: "button",
            class: "flex flex-center flex-middle",
            tabindex: "-1",
            onClick: le => this.handleEmojiClick({
              e: le,
              emoji: va
            }),
            onMouseEnter: () => this.handleEmojiOver(Sa),
            onMouseLeave: () => this.handleEmojiOver(),
            style: {
              width: this.props.emojiButtonSize,
              height: this.props.emojiButtonSize,
              fontSize: this.props.emojiSize,
              lineHeight: 0
            },
            children: [aa("div", {
              "aria-hidden": "true",
              class: `background ${Tc ? "selected" : ""} ${$a ? "first-search-result" : ""}`,
              style: {
                borderRadius: this.props.emojiButtonRadius
              }
            }), aa((0, xa), {
              emoji: va,
              set: this.props.set,
              size: this.props.emojiSize,
              skin: Nb,
              spritesheet: !0,
              getSpritesheetURL: this.props.getSpritesheetURL
            })]
          })
        }, Ed);
      }
      renderSearch() {
        var va = this.props.previewPosition === "none" || this.props.skinTonePosition === "search";
        return aa("div", {
          children: aa("div", {
            class: "flex flex-middle",
            children: [aa("div", {
              class: "search relative flex-grow",
              children: [aa("input", {
                type: "search",
                ref: this.refs.searchInput,
                placeholder: "Search emoji",
                onClick: this.handleSearchClick,
                onInput: this.handleSearchInput,
                onKeyDown: this.handleSearchKeyDown,
                autoComplete: "off"
              }), this.state.searchResults && !1]
            }), va && this.renderSkinToneButton()]
          })
        });
      }
      renderSearchResults() {
        var {searchResults: va} = this.state;
        return va ? aa("div", {
          class: "category",
          ref: this.refs.search,
          children: [aa("div", {
            class: `sticky padding-small-lr pt-16 pb-10 align-${this.dir[0]} category-title`,
            children: (0, Le).categories.search
          }), aa("div", {
            children: va.length ? va.map((Sa, $a) => aa("div", {
              class: "flex gap-10",
              children: Sa.map((ub, Nb) => this.renderEmojiButton(ub, {
                isFirstSearchResult: $a === 0 && Nb === 0,
                pos: [$a, Nb],
                posinset: $a * this.props.perLine + Nb + 1,
                grid: va
              }))
            })) : aa("div", {
              class: `padding-small-lr pb-16 align-${this.dir[0]}`,
              children: this.props.onAddCustomEmoji && aa("button", {
                type: "button",
                onClick: this.props.onAddCustomEmoji,
                children: "Add emoji"
              })
            })
          })]
        }) : null;
      }
      renderCategories() {
        var {categories: va} = (0, Pc), Sa = !!this.state.searchResults, $a = this.getPerLine();
        return aa("div", {
          style: {
            visibility: Sa ? "hidden" : void 0,
            display: Sa ? "none" : void 0,
            height: "100%"
          },
          children: va.map(ub => {
            var {root: Nb, rows: nc} = this.refs.categories.get(ub.id);
            return aa("div", {
              "data-id": ub.target ? ub.target.id : ub.id,
              class: "category",
              ref: Nb,
              children: [aa("div", {
                class: `sticky padding-small-lr pt-16 pb-10 align-${this.dir[0]} category-title`,
                children: ub.name || (0, Le).categories[ub.id]
              }), aa("div", {
                class: "relative pb-16",
                style: {
                  height: nc.length * this.props.emojiButtonSize
                },
                children: nc.map((Tc, Ed) => {
                  var le = this.state.visibleRows[Tc.index - Tc.index % 10], Td = ("current" in Tc) ? Tc : void 0;
                  if (!le && !Td) return null;
                  var bg = Ed * $a;
                  bg = ub.emojis.slice(bg, bg + $a);
                  bg.length < $a && bg.push(...Array($a - bg.length));
                  return aa("div", {
                    "data-index": Tc.index,
                    ref: Td,
                    class: "flex gap-10",
                    style: {
                      top: Ed * this.props.emojiButtonSize
                    },
                    children: le && bg.map((nd, kf) => {
                      if (!nd) return aa("div", {
                        style: {
                          width: this.props.emojiButtonSize,
                          height: this.props.emojiButtonSize
                        }
                      });
                      nd = (0, Ra).get(nd);
                      return this.renderEmojiButton(nd, {
                        pos: [Tc.index, kf],
                        posinset: Tc.posinset + kf,
                        grid: this.grid
                      });
                    })
                  }, Tc.index);
                })
              })]
            });
          })
        });
      }
      renderSkinToneButton() {
        return this.props.skinTonePosition === "none" ? null : aa("div", {
          class: "flex flex-auto flex-center flex-middle",
          style: {
            position: "relative",
            width: this.props.emojiButtonSize,
            height: this.props.emojiButtonSize
          },
          children: aa("button", {
            type: "button",
            ref: this.refs.skinToneButton,
            class: "skin-tone-button flex flex-auto flex-center flex-middle",
            "aria-label": (0, Le).skins.choose,
            title: (0, Le).skins.choose,
            onClick: va => {
              va.stopPropagation();
              va.preventDefault();
              return this.setState({
                showSkinOverlay: !this.state.showSkinOverlay
              });
            },
            style: {
              width: this.props.emojiSize,
              height: this.props.emojiSize
            },
            children: aa((0, xa), {
              set: this.props.set,
              id: "raised_hand",
              size: 18,
              skin: this.getEffectiveSkin(),
              spritesheet: !0,
              getSpritesheetURL: this.props.getSpritesheetURL
            })
          })
        });
      }
      renderLiveRegion() {
        var va = this.getEmojiByPos(this.state.pos);
        return aa("div", {
          "aria-live": "polite",
          class: "sr-only",
          children: va ? va.name : ""
        });
      }
      renderSkins() {
        var va = this.refs.skinToneButton.current.getBoundingClientRect(), Sa = this.base.getBoundingClientRect(), $a = {};
        this.dir === "ltr" ? $a.right = Sa.right - va.right - 3 : $a.left = va.left - Sa.left - 3;
        this.props.previewPosition === "bottom" && this.props.skinTonePosition === "preview" ? $a.bottom = Sa.bottom - va.top + 6 : ($a.top = va.bottom - Sa.top + 3, $a.bottom = "auto");
        return aa("div", {
          ref: this.refs.menu,
          role: "radiogroup",
          dir: this.dir,
          "aria-label": (0, Le).skins.choose,
          class: "menu hidden",
          "data-position": $a.top ? "top" : "bottom",
          style: $a,
          children: [...Array(6).keys()].map(ub => {
            var Nb = ub + 1;
            ub = this.state.skin === Nb;
            return aa("div", {
              children: [aa("input", {
                type: "radio",
                name: "skin-tone",
                value: Nb,
                "aria-label": (0, Le).skins[Nb],
                ref: ub ? this.refs.skinToneRadio : null,
                defaultChecked: ub,
                onChange: () => this.handleSkinMouseOver(Nb),
                onKeyDown: nc => {
                  if (nc.code === "Enter" || nc.code === "Space" || nc.code === "Tab") (nc.preventDefault(), this.handleSkinClick(Nb));
                }
              }), aa("button", {
                tabindex: "-1",
                type: "button",
                onClick: () => this.handleSkinClick(Nb),
                onMouseEnter: () => this.handleSkinMouseOver(Nb),
                onMouseLeave: () => this.handleSkinMouseOver(),
                class: "option flex flex-grow flex-middle",
                children: [aa("span", {
                  class: `skin-tone skin-tone-${Nb}`
                }), aa("span", {
                  class: "margin-small-lr",
                  children: (0, Le).skins[Nb]
                })]
              })]
            });
          })
        });
      }
      render() {
        var va = this.props.perLine * this.props.emojiButtonSize;
        return aa("section", {
          id: "root",
          class: "flex flex-column",
          dir: this.dir,
          style: {
            width: this.props.dynamicWidth ? "100%" : `calc(${va}px + (var(--padding) + var(--sidebar-width)))`
          },
          "data-emoji-set": this.props.set,
          "data-theme": this.state.theme,
          "data-menu": this.state.showSkins ? "" : void 0,
          children: [this.props.previewPosition === "top" && this.renderPreview(), this.props.navPosition === "top" && this.renderNav(), this.props.searchPosition === "sticky" && aa("div", {
            class: "padding-lr sticky-search",
            children: this.renderSearch()
          }), aa("div", {
            ref: this.refs.scroll,
            class: "em-scroll flex-grow padding-lr",
            children: aa("div", {
              style: {
                width: this.props.dynamicWidth ? "100%" : va,
                height: "100%"
              },
              children: [this.props.searchPosition === "static" && this.renderSearch(), this.renderSearchResults(), this.renderCategories()]
            })
          }), aa("div", {
            class: "em-scroll-gradient"
          }), this.props.navPosition === "bottom" && this.renderNav(), this.props.previewPosition === "bottom" && this.renderPreview(), this.renderLiveRegion()]
        });
      }
    }
    var oa = (0, te);
    class Da extends oa {
      constructor(va) {
        super(va, {
          styles: (0, Gb && Gb.__esModule ? Gb.default : Gb)
        });
      }
      async connectedCallback() {
        var va = Z(this.props, (0, uf), this);
        va.element = this;
        va.ref = Sa => {
          this.component = Sa;
        };
        await ca(va);
        this.disconnected || ha(aa((0, mb), {
          ...va
        }), this.shadowRoot);
      }
    }
    Da.Props = (0, uf);
    typeof customElements === "undefined" || customElements.get("em-emoji-picker") || customElements.define("em-emoji-picker", Da);
    var Gb = {};
    Gb = ':host {\n  border-radius: var(--border-radius);\n  width: 330px;\n  height: 316px;\n  min-height: 230px;\n  box-shadow: none;\n  --border-radius: 8px;\n  --category-icon-size: 18px;\n  --font-family: "DIN Next", system-ui, "Apple Color Emoji", "Segoe UI Emoji", "Segoe UI Symbol", "Noto Color Emoji", sans-serif;\n  --font-size: 15px;\n  --preview-placeholder-size: 21px;\n  --preview-title-size: .9em;\n  --preview-subtitle-size: .9em;\n  --shadow-color: 0deg 0% 0%;\n  --shadow: .3px .5px 2.7px hsl(var(--shadow-color) / .14), .4px .8px 1px -3.2px hsl(var(--shadow-color) / .14), 1px 2px 2.5px -4.5px hsl(var(--shadow-color) / .14);\n  --gray-1-2-5: 24, 34, 43;\n  --gray-1-5: 34, 46, 58;\n  --gray-2: 41, 56, 69;\n  --gray-2-5: 56, 73, 87;\n  --gray-3: 75, 92, 107;\n  --gray-3-5: 92, 104, 115;\n  --gray-4: 120, 136, 150;\n  --gray-5: 158, 173, 186;\n  --gel-tint-thick: #7980864d;\n  --search-color: #fff;\n  --search-placeholder-color: rgb(var(--gray-5));\n  display: flex;\n}\n\n[data-theme\x3d"light"] {\n  --em-rgb-color: var(--rgb-color, 255, 255, 255);\n  --em-rgb-accent: var(--rgb-accent, 156, 66, 228);\n  --em-rgb-background: var(--rgb-background, var(--gray-3));\n  --em-rgb-input: var(--rgb-input, 255, 255, 255);\n  --em-color-border: var(--color-border, #0000000d);\n  --em-color-border-over: var(--color-border-over, #0000001a);\n  --em-search-border: none;\n  --em-search-background: rgb(var(--gray-2-5));\n  --em-search-color: var(--search-color);\n  --em-search-placeholder-color: var(--search-placeholder-color);\n  --em-preview-border-top: 1px solid #ffffff1a;\n  --em-color-emoji-button-hover: rgb(var(--gray-4));\n  --em-category-background-shadow: 0 1px 6px 0 #0000001a, 0 0 2px 0 #ffffff2e inset;\n  --em-category-title-color: var(--gray-7, #dfe6ed);\n  --em-color-scrollbar: var(--sb-col, #9eadba80);\n}\n\n[data-theme\x3d"dark"] {\n  --em-rgb-color: var(--rgb-color, 222, 222, 221);\n  --em-rgb-accent: var(--rgb-accent, 156, 66, 228);\n  --em-rgb-background: var(--rgb-background, var(--gray-1-2-5));\n  --em-rgb-input: var(--rgb-input, #374553);\n  --em-color-border: var(--color-border, #222e3a);\n  --em-color-border-over: var(--color-border-over, #fff3);\n  --em-search-border: 1px solid rgb(var(--gray-2));\n  --em-search-background: rgb(var(--gray-1-5));\n  --em-search-color: var(--search-color);\n  --em-search-placeholder-color: var(--search-placeholder-color);\n  --em-preview-border-top: 1px solid #222e3a;\n  --em-color-emoji-button-hover: rgb(var(--gray-2));\n  --em-category-background-shadow: none;\n  --em-category-title-color: var(--gray-6, #c3cfd9);\n  --em-color-scrollbar: rgba(var(--gray-3-5));\n}\n\n#root {\n  --color-a: rgb(var(--em-rgb-color));\n  --color-b: var(--Global-Gray-6, #c3cfd9);\n  --color-c: rgba(var(--em-rgb-color), .45);\n  --padding: 8px;\n  --padding-small: calc(var(--padding) / 2);\n  --sidebar-width: 16px;\n  --sb-thumb: var(--em-color-border);\n  --sb-thumb-hover: var(--em-color-border-over);\n  --duration: .225s;\n  --duration-fast: .125s;\n  --duration-instant: 50ms;\n  --easing: cubic-bezier(.4, 0, .2, 1);\n}\n\n@media (prefers-reduced-motion) {\n  #root {\n    --duration: 0;\n    --duration-fast: 0;\n    --duration-instant: 0;\n  }\n}\n\n#root {\n  text-align: left;\n  border-radius: var(--border-radius);\n  background-color: rgb(var(--em-rgb-background));\n  width: 100%;\n  position: relative;\n}\n\n#root[data-menu] button {\n  cursor: auto;\n}\n\n#root[data-menu] .menu button {\n  cursor: pointer;\n}\n\n:host, #root, input, button {\n  color: rgb(var(--em-rgb-color));\n  font-family: var(--font-family);\n  font-size: var(--font-size);\n  -webkit-font-smoothing: antialiased;\n  -moz-osx-font-smoothing: grayscale;\n  line-height: normal;\n}\n\n*, :before, :after {\n  box-sizing: border-box;\n  min-width: 0;\n  margin: 0;\n  padding: 0;\n}\n\n.relative {\n  position: relative;\n}\n\n.flex {\n  display: flex;\n}\n\n.flex-auto {\n  flex: none;\n}\n\n.flex-center {\n  justify-content: center;\n}\n\n.flex-between {\n  justify-content: space-between;\n}\n\n.flex-column {\n  flex-direction: column;\n}\n\n.flex-grow {\n  flex: auto;\n}\n\n.flex-middle {\n  align-items: center;\n}\n\n.flex-wrap {\n  flex-wrap: wrap;\n}\n\n.padding {\n  padding: var(--padding);\n}\n\n.padding-t {\n  padding-top: var(--padding);\n}\n\n.padding-lr {\n  padding-left: var(--padding) !important;\n  padding-right: var(--padding) !important;\n}\n\n.padding-r {\n  padding-right: var(--padding);\n}\n\n.padding-small {\n  padding: var(--padding-small);\n}\n\n.padding-small-b {\n  padding-bottom: var(--padding-small);\n}\n\n.pb-10 {\n  padding-bottom: 10px;\n}\n\n.pb-16 {\n  padding-bottom: 16px;\n}\n\n.pt-16 {\n  padding-top: 16px;\n}\n\n.padding-small-lr {\n  padding-left: var(--padding-small);\n  padding-right: var(--padding-small);\n}\n\n.margin {\n  margin: var(--padding);\n}\n\n.margin-r {\n  margin-right: var(--padding);\n}\n\n.margin-l {\n  margin-left: var(--padding);\n}\n\n.margin-small-l {\n  margin-left: var(--padding-small);\n}\n\n.margin-small-lr {\n  margin-left: var(--padding-small);\n  margin-right: var(--padding-small);\n}\n\n.align-l {\n  text-align: left;\n}\n\n.align-r {\n  text-align: right;\n}\n\n.color-a {\n  color: var(--color-a);\n}\n\n.color-b {\n  color: var(--color-b);\n}\n\n.color-c {\n  color: var(--color-c);\n}\n\n.ellipsis {\n  white-space: nowrap;\n  text-overflow: ellipsis;\n  width: auto;\n  max-width: 100%;\n  overflow: hidden;\n}\n\n.sr-only {\n  width: 1px;\n  height: 1px;\n  position: absolute;\n  top: auto;\n  left: -10000px;\n  overflow: hidden;\n}\n\na {\n  cursor: pointer;\n  color: rgb(var(--em-rgb-accent));\n}\n\na:hover {\n  text-decoration: underline;\n}\n\n.spacer {\n  height: 10px;\n}\n\n[dir\x3d"rtl"] .em-scroll {\n  padding-left: 0;\n  padding-right: var(--padding);\n}\n\n.em-scroll-gradient {\n  z-index: 1;\n  pointer-events: none;\n  background: linear-gradient(to bottom, #0000, rgb(var(--em-rgb-background)));\n  width: 100%;\n  height: 14px;\n  display: block;\n  position: absolute;\n  bottom: 42px;\n  left: 0;\n  right: 0;\n}\n\n.em-scroll {\n  padding-right: 0;\n  overflow: hidden auto;\n}\n\n.em-scroll::-webkit-scrollbar {\n  width: var(--sidebar-width);\n  height: var(--sidebar-width);\n}\n\n.em-scroll::-webkit-scrollbar-track {\n  border: 0;\n}\n\n.em-scroll::-webkit-scrollbar-button {\n  width: 0;\n  height: 0;\n  display: none;\n}\n\n.em-scroll::-webkit-scrollbar-corner {\n  background-color: #0000;\n}\n\n.em-scroll::-webkit-scrollbar-thumb {\n  border: 4px solid rgb(var(--em-rgb-background));\n  border-radius: 8px;\n  min-height: 65px;\n}\n\n.em-scroll:hover::-webkit-scrollbar-thumb {\n  background-color: var(--em-color-scrollbar);\n}\n\n.sticky {\n  z-index: 1;\n  background-color: rgba(var(--em-rgb-background), .9);\n  backdrop-filter: blur(4px);\n  font-weight: 500;\n  position: sticky;\n  top: -1px;\n}\n\n[dir\x3d"rtl"] .search input[type\x3d"search"] {\n  padding: 10px 2.2em 10px 2em;\n}\n\n[dir\x3d"rtl"] .search .loupe {\n  left: auto;\n  right: .7em;\n}\n\n[dir\x3d"rtl"] .search .delete {\n  left: .7em;\n  right: auto;\n}\n\n.search {\n  z-index: 2;\n  position: relative;\n}\n\n.search input[type\x3d"search"] {\n  border: 0;\n  border: var(--em-search-border);\n  background-color: var(--em-search-background);\n  width: 100%;\n  color: var(--em-search-color);\n  transition-duration: var(--duration);\n  transition-property: background-color, box-shadow;\n  transition-timing-function: var(--easing);\n  border-radius: 4px;\n  outline: 0;\n  padding: 8px;\n  display: block;\n}\n\n.search input[type\x3d"search"]::placeholder {\n  color: var(--em-search-placeholder-color);\n  font-size: 15px;\n  font-weight: 500;\n  line-height: 16px;\n}\n\n.search input[type\x3d"search"] {\n  appearance: none;\n}\n\n.search input[type\x3d"search"]::-webkit-search-decoration {\n  appearance: none;\n}\n\n.search input[type\x3d"search"]::-webkit-search-cancel-button {\n  appearance: none;\n}\n\n.search input[type\x3d"search"]::-webkit-search-results-button {\n  appearance: none;\n}\n\n.search input[type\x3d"search"]::-webkit-search-results-decoration {\n  appearance: none;\n}\n\n.search .icon {\n  z-index: 1;\n  color: rgba(var(--em-rgb-color), .7);\n  position: absolute;\n  top: 50%;\n  transform: translateY(-50%);\n}\n\n.search .loupe {\n  pointer-events: none;\n  left: .7em;\n}\n\n.search .delete {\n  right: .7em;\n}\n\nsvg {\n  width: 1em;\n  height: 1em;\n}\n\nbutton {\n  appearance: none;\n  cursor: pointer;\n  color: currentColor;\n  background-color: #0000;\n  border: 0;\n}\n\n#nav {\n  z-index: 2;\n  padding-top: 12px;\n  padding-bottom: 12px;\n  padding-right: var(--sidebar-width);\n  padding-left: var(--padding);\n  position: relative;\n}\n\n#nav button {\n  width: 30.2px;\n  color: var(--color-b);\n  transition: color var(--duration) var(--easing);\n}\n\n#nav button:hover {\n  color: #fff;\n}\n\n#nav svg, #nav img {\n  width: var(--category-icon-size);\n  height: var(--category-icon-size);\n}\n\n#nav[dir\x3d"rtl"] .icon-background {\n  left: auto;\n  right: 0;\n}\n\n#nav .icon-background {\n  z-index: -1;\n  background-color: rgb(var(--em-rgb-accent));\n  width: 28px;\n  height: 28px;\n  box-shadow: var(--em-category-background-shadow);\n  transition: transform var(--duration) var(--easing);\n  border-radius: 3px;\n  position: absolute;\n  bottom: -5px;\n  left: 1px;\n}\n\n#nav button[data-selected] * {\n  color: #fff;\n}\n\n#nav button[data-disabled] {\n  opacity: .35;\n  pointer-events: none;\n}\n\n#root .sticky-search {\n  padding-left: var(--padding-small);\n  position: relative;\n}\n\n#root .sticky-search:after {\n  content: "";\n  background: linear-gradient(to bottom, var(--em-color-border), transparent);\n  position: absolute;\n  bottom: 0;\n  left: 0;\n  right: 0;\n}\n\n#preview {\n  z-index: 2;\n  width: 100%;\n  height: 42px;\n  padding: var(--padding);\n  transition: opacity var(--duration) var(--easing);\n  border-top: var(--em-preview-border-top);\n  justify-content: space-between;\n  align-items: center;\n  display: flex;\n  position: relative;\n}\n\n#preview .preview-placeholder {\n  font-size: var(--preview-placeholder-size);\n}\n\n#preview .preview-title {\n  font-size: var(--preview-title-size);\n  font-weight: 500;\n}\n\n#preview .preview-emoji {\n  flex: auto;\n  align-items: center;\n  display: flex;\n}\n\n#preview .preview-subtitle {\n  font-size: var(--preview-subtitle-size);\n}\n\n#preview .add-emoji-button {\n  isolation: isolate;\n  background-blend-mode: screen;\n  color: rgb(var(--em-rgb-color));\n  background-color: var(--gel-tint-thick);\n  transition: background-color var(--duration) var(--easing), box-shadow var(--duration) var(--easing);\n  border-radius: 3px;\n  flex-direction: column;\n  justify-content: center;\n  align-items: center;\n  padding: 5px 8px;\n  font-size: 14px;\n  font-weight: 500;\n  display: flex;\n}\n\n#preview .add-emoji-button:hover {\n  background-color: var(--em-color-border-over);\n}\n\n.skin-overlay {\n  z-index: 3;\n  background-color: rgba(var(--em-rgb-background), .98);\n  backdrop-filter: blur(2px);\n  flex-direction: column;\n  justify-content: center;\n  align-items: center;\n  display: flex;\n  position: absolute;\n  inset: 0;\n}\n\n.skin-overlay .skin-choice {\n  border-radius: var(--border-radius);\n  box-shadow: none;\n  background: none;\n  margin: 0 6px;\n  padding: 6px;\n}\n\n.skin-overlay .skin-choice.selected {\n  box-shadow: 0 0 0 2px rgb(var(--em-rgb-accent));\n  background-color: var(--em-color-border);\n}\n\n.skinbar {\n  opacity: 1;\n  border-top-width: 1px;\n  justify-content: space-between;\n  align-items: center;\n  width: 100%;\n  padding-top: 6px;\n  padding-bottom: 6px;\n  display: flex;\n}\n\n.skinbar-left {\n  letter-spacing: 0;\n  vertical-align: middle;\n  flex: auto;\n  font-size: 12px;\n  font-style: normal;\n  font-weight: 400;\n  line-height: 12px;\n}\n\n.skinbar-right {\n  align-items: center;\n  gap: 2px;\n}\n\n.skin-swatch {\n  border-radius: var(--border-radius);\n  background: none;\n  justify-content: center;\n  align-items: center;\n  width: 26px;\n  height: 26px;\n  padding: 4px;\n  line-height: 0;\n  display: inline-flex;\n}\n\n.skin-swatch.selected {\n  color: #fff;\n  background-color: #8f2be0;\n}\n\n.preview-title-container {\n  width: inherit;\n  flex-direction: column;\n  justify-content: flex-start;\n  padding: 6px;\n  display: flex;\n}\n\n.category:last-child {\n  min-height: calc(100% + 1px);\n}\n\n.category .category-title {\n  color: var(--em-category-title-color);\n  font-size: 14px;\n  font-weight: 500;\n  line-height: 14px;\n}\n\n.category .flex.gap-10[data-index] {\n  will-change: top, transform;\n  width: 100%;\n  min-height: 1px;\n  position: absolute;\n  left: 0;\n  right: 0;\n}\n\n.category button {\n  font-family: -apple-system, BlinkMacSystemFont, Helvetica Neue, sans-serif;\n  position: relative;\n}\n\n.category button \x3e * {\n  position: relative;\n}\n\n.category button .background {\n  opacity: 0;\n  background-color: var(--em-color-emoji-button-hover);\n  transition: opacity var(--duration-fast) var(--easing) var(--duration-instant);\n  position: absolute;\n  inset: 0;\n}\n\n.category button .first-search-result {\n  background-color: #fff !important;\n}\n\n.category button:hover .background {\n  transition-duration: var(--duration-instant);\n  transition-delay: 0s;\n}\n\n.category button[aria-selected] .background, .category button[data-selected] .background {\n  opacity: 1;\n}\n\n.category button[data-keyboard] .background {\n  transition: none;\n}\n\n.row {\n  width: 100%;\n  position: absolute;\n  top: 0;\n  left: 0;\n}\n\n.skin-tone-button {\n  border-radius: var(--border-radius);\n  border: 1px solid #0000;\n}\n\n.skin-tone-button:hover {\n  background: var(--em-color-border);\n  width: 30px !important;\n  height: 30px !important;\n}\n\n.skin-tone-button:active .skin-tone {\n  transform: scale(.85) !important;\n}\n\n.skin-tone-button .skin-tone {\n  transition: transform var(--duration) var(--easing);\n}\n\n.skin-tone-button[aria-selected] {\n  background-color: var(--em-color-border);\n  border-top-color: #0000000d;\n  border-bottom-color: #0000;\n  border-left-width: 0;\n  border-right-width: 0;\n}\n\n.skin-tone-button[aria-selected] .skin-tone {\n  transform: scale(.9);\n}\n\n.menu {\n  z-index: 2;\n  white-space: nowrap;\n  border: 1px solid var(--em-color-border);\n  background-color: rgba(var(--em-rgb-background), .9);\n  backdrop-filter: blur(4px);\n  border-radius: var(--border-radius);\n  transition-property: opacity, transform;\n  transition-duration: var(--duration);\n  transition-timing-function: var(--easing);\n  padding: 4px;\n  position: absolute;\n  box-shadow: 1px 1px 5px #0000000d;\n}\n\n.menu.hidden {\n  opacity: 0;\n}\n\n.menu[data-position\x3d"bottom"] {\n  transform-origin: 100% 100%;\n}\n\n.menu[data-position\x3d"bottom"].hidden {\n  transform: scale(.9)rotate(-3deg)translateY(5%);\n}\n\n.menu[data-position\x3d"top"] {\n  transform-origin: 100% 0;\n}\n\n.menu[data-position\x3d"top"].hidden {\n  transform: scale(.9)rotate(3deg)translateY(-5%);\n}\n\n.menu input[type\x3d"radio"] {\n  clip: rect(0 0 0 0);\n  border: 0;\n  width: 1px;\n  height: 1px;\n  margin: 0;\n  padding: 0;\n  position: absolute;\n  overflow: hidden;\n}\n\n.menu input[type\x3d"radio"]:checked + .option {\n  box-shadow: 0 0 0 2px rgb(var(--em-rgb-accent));\n}\n\n.option {\n  border-radius: var(--border-radius);\n  width: 100%;\n  padding: 4px 6px;\n}\n\n.option:hover {\n  color: #fff;\n  background-color: rgb(var(--em-rgb-accent));\n}\n\n.skin-tone {\n  border-radius: 100%;\n  width: 16px;\n  height: 16px;\n  display: inline-block;\n  position: relative;\n  overflow: hidden;\n}\n\n.skin-tone:after {\n  content: "";\n  mix-blend-mode: overlay;\n  background: linear-gradient(#fff3, #0000);\n  border: 1px solid #000c;\n  border-radius: 100%;\n  position: absolute;\n  inset: 0;\n  box-shadow: inset 0 -2px 3px #000, inset 0 1px 2px #fff;\n}\n\n.skin-tone-1 {\n  background-color: #ffc93a;\n}\n\n.skin-tone-2 {\n  background-color: #ffdab7;\n}\n\n.skin-tone-3 {\n  background-color: #e7b98f;\n}\n\n.skin-tone-4 {\n  background-color: #c88c61;\n}\n\n.skin-tone-5 {\n  background-color: #a46134;\n}\n\n.skin-tone-6 {\n  background-color: #5d4437;\n}\n\n.gap-10 {\n  gap: 10px;\n}\n\n[data-emoji-set\x3d"twitter"] .skin-tone:after {\n  box-shadow: none;\n  border-color: #00000080;\n}\n\n[data-emoji-set\x3d"twitter"] .skin-tone-1 {\n  background-color: #fade72;\n}\n\n[data-emoji-set\x3d"twitter"] .skin-tone-2 {\n  background-color: #f3dfd0;\n}\n\n[data-emoji-set\x3d"twitter"] .skin-tone-3 {\n  background-color: #eed3a8;\n}\n\n[data-emoji-set\x3d"twitter"] .skin-tone-4 {\n  background-color: #cfad8d;\n}\n\n[data-emoji-set\x3d"twitter"] .skin-tone-5 {\n  background-color: #a8805d;\n}\n\n[data-emoji-set\x3d"twitter"] .skin-tone-6 {\n  background-color: #765542;\n}\n\n[data-emoji-set\x3d"google"] .skin-tone:after {\n  box-shadow: inset 0 0 2px 2px #0006;\n}\n\n[data-emoji-set\x3d"google"] .skin-tone-1 {\n  background-color: #f5c748;\n}\n\n[data-emoji-set\x3d"google"] .skin-tone-2 {\n  background-color: #f1d5aa;\n}\n\n[data-emoji-set\x3d"google"] .skin-tone-3 {\n  background-color: #d4b48d;\n}\n\n[data-emoji-set\x3d"google"] .skin-tone-4 {\n  background-color: #aa876b;\n}\n\n[data-emoji-set\x3d"google"] .skin-tone-5 {\n  background-color: #916544;\n}\n\n[data-emoji-set\x3d"google"] .skin-tone-6 {\n  background-color: #61493f;\n}\n\n[data-emoji-set\x3d"facebook"] .skin-tone:after {\n  border-color: #0006;\n  box-shadow: inset 0 -2px 3px #000, inset 0 1px 4px #fff;\n}\n\n[data-emoji-set\x3d"facebook"] .skin-tone-1 {\n  background-color: #f5c748;\n}\n\n[data-emoji-set\x3d"facebook"] .skin-tone-2 {\n  background-color: #f1d5aa;\n}\n\n[data-emoji-set\x3d"facebook"] .skin-tone-3 {\n  background-color: #d4b48d;\n}\n\n[data-emoji-set\x3d"facebook"] .skin-tone-4 {\n  background-color: #aa876b;\n}\n\n[data-emoji-set\x3d"facebook"] .skin-tone-5 {\n  background-color: #916544;\n}\n\n[data-emoji-set\x3d"facebook"] .skin-tone-6 {\n  background-color: #61493f;\n}\n';
})(null, module, module.exports);
export const Picker = module.exports.Picker;
export const init = module.exports.init;
export const SearchIndex = module.exports.SearchIndex;
export const getEmojiDataFromNative = module.exports.getEmojiDataFromNative;
