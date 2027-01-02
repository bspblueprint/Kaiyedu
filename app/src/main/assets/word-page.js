// Shows a Word document as separate pages and lets the person edit it on the page.
// WordHtml.kt writes the page; WordSaver.kt puts the changes back into the .docx file.
'use strict';
const K = (() => {
  const $ = id => document.getElementById(id), GAP = 12;
  const paper = $('paper'), flow = $('flow'), floats = $('floats'), doc = $('doc');
  const host = (type, value) => { if (window.Host) window.Host.event(type, String(value)); };
  let [mt, mr, mb, ml] = SHEET.m, H = 0, G = 0, pages = 1, editable = false, changed = false, timer = 0, newLists = 0, drawn = false;

  // ---- pages ----
  // Floats as wide as the page stand where one page ends and the next begins. Lines of text flow around them by
  // themselves, so a paragraph can run on to the next page without being cut up.

  function area(id, page) {
    const t = $(id); if (!t.innerHTML) return null;
    const d = document.createElement('div'); d.className = 'hf'; d.contentEditable = 'false';
    d.style.width = (SHEET.w - ml - mr) + 'px'; d.append(t.content.cloneNode(true));
    d.querySelectorAll('.pn').forEach(e => e.textContent = page);
    return d;
  }

  function measureAreas() {
    const height = id => { const d = area(id, 1); if (!d) return 0; d.style.visibility = 'hidden'; paper.append(d); const h = d.offsetHeight; d.remove(); return h; };
    const top = Math.max(height('h'), height('h1')), bottom = Math.max(height('f'), height('f1'));
    if (top) mt = Math.max(mt, SHEET.edge[0] + top + 4);
    if (bottom) mb = Math.max(mb, SHEET.edge[1] + bottom + 4);
    H = SHEET.h - mt - mb; G = mb + GAP + mt;
    paper.style.width = SHEET.w + 'px'; paper.style.padding = `${mt}px ${mr}px ${mb}px ${ml}px`;
  }

  const P = () => H + G;
  const y = e => e.getBoundingClientRect().top - flow.getBoundingClientRect().top;
  const pageAt = v => Math.max(0, Math.floor((v + 0.5) / P()));

  function makeGap() {
    const g = document.createElement('div'); g.className = 'fg pg'; g.contentEditable = 'false'; g.style.height = G + 'px';
    return g;
  }

  function setGaps(n) {
    while (floats.children.length > n * 2) { floats.lastChild.remove(); }
    while (floats.children.length < n * 2) {
      const f = document.createElement('div'); f.className = 'fp pg'; f.style.height = H + 'px';
      floats.append(f, makeGap());
    }
  }

  function layoutTable(tw) {
    const table = tw.firstElementChild;
    table.querySelectorAll('.pg').forEach(e => e.remove());
    table.querySelectorAll('td[data-rs]').forEach(c => { c.rowSpan = +c.dataset.rs; c.removeAttribute('data-rs'); });
    tw.style.paddingTop = ''; table.style.top = '';
    const rows = [...table.rows], tops = rows.map(r => y(r)), heights = rows.map(r => r.offsetHeight);
    let shift = 0;
    for (let i = 0; i < rows.length; i++) {
      let t = tops[i] + shift, end = pageAt(t) * P() + H;
      if (t + heights[i] <= end + 0.5) continue;
      const small = heights[i] < H * 0.4 || end - t < 24, next = end + G - t;
      if (small) {
        if (i === 0) { tw.style.paddingTop = table.style.top = next + 'px'; shift += next; }
        else {
          const gap = document.createElement('tr'); gap.className = 'gap pg'; gap.contentEditable = 'false';
          let free = 0; for (const c of rows[i].cells) free += c.colSpan;
          // a tall cell that began further up has to reach over the gap as well
          rows.slice(Math.max(0, i - 60), i).forEach((r, k, all) => { for (const c of r.cells) if (c.rowSpan > all.length - k) { c.dataset.rs = c.dataset.rs || c.rowSpan; c.rowSpan++; } });
          gap.innerHTML = `<td colspan="${free}" style="height:${next}px"></td>`;
          rows[i].before(gap); shift += next;
        }
        if (heights[i] <= H) continue;
        t = tops[i] + shift; end = pageAt(t) * P() + H;
      }
      // a row taller than its page: the text in each cell goes on below the gap
      for (const c of rows[i].cells) {
        let from = y(c) + parseFloat(getComputedStyle(c).paddingTop), e = end, last = null;
        for (let k = 0; k < 40 && y(c) + c.offsetHeight > e; k++) {
          const f = document.createElement('div'); f.className = 'fp pg'; f.contentEditable = 'false'; f.style.height = Math.max(0, e - from) + 'px';
          const g = makeGap();
          if (last) last.after(f, g); else c.prepend(f, g);
          last = g; from = e + G; e += P();
        }
      }
      shift += rows[i].offsetHeight - heights[i];
    }
    tw.style.height = (table.offsetHeight + (parseFloat(tw.style.paddingTop) || 0)) + 'px';
    tw.style.boxSizing = 'border-box';
  }

  function paginate() {
    timer = 0;
    wrapTables();
    setGaps(Math.max(pages, Math.ceil(doc.offsetHeight / P()) + 1));
    const heads = doc.querySelectorAll(':scope>p[style*="--push"]'); heads.forEach(e => e.style.removeProperty('--push'));
    for (const e of doc.querySelectorAll(':scope>.brk,:scope>.tw,:scope>p[data-k],:scope>p[data-n],:scope>p[style*="text-indent:-"]')) {
      if (e.tagName === 'P') {
        if (!e.dataset.k) {
          // a line that begins further left fits beside the gap between two pages: its number would be lost there
          const t = y(e), end = pageAt(t) * P() + H; if (t + e.offsetHeight <= end) continue;
          const first = document.createTreeWalker(e, 4).nextNode(); if (!first) continue;
          const r = document.createRange(); r.setStart(first, 0); r.setEnd(first, Math.min(1, first.length));
          if (r.getBoundingClientRect().top - flow.getBoundingClientRect().top >= end) e.style.setProperty('--push', (end - t + G) + 'px');
          continue;
        }
        // a heading stays with the first line of what follows
        const t = y(e), end = pageAt(t) * P() + H, next = e.nextElementSibling;
        if (next && next.className !== 'brk' && t > pageAt(t) * P() + 1 && t + e.offsetHeight + 34 > end && t < end) e.style.setProperty('--push', (end - t) + 'px');
        continue;
      }
      if (e.className === 'brk') {
        e.style.height = '0px';
        const t = y(e), rest = pageAt(t) * P() + H - t;
        e.style.height = Math.max(0, rest) + 'px';
      } else layoutTable(e);
      if (y(e) + e.offsetHeight > (floats.children.length / 2) * P()) setGaps(Math.ceil((y(e) + e.offsetHeight) / P()) + 2);
    }
    const end = flow.querySelector('.notes') || doc;
    const count = () => Math.max(1, pageAt(y(end) + end.offsetHeight - 2) + 1);
    let n = count();
    for (let i = 0; i < 4 && floats.children.length / 2 < n; i++) { setGaps(n); n = count(); }
    setGaps(n - 1);
    paper.style.height = (n * SHEET.h + (n - 1) * GAP) + 'px';
    if (n !== pages || !drawn) {
      pages = n; drawn = true;
      paper.querySelectorAll(':scope>.hf,:scope>.cover').forEach(e => e.remove());
      // what stands between two pages, over the lines of a table that goes on
      for (let i = 1; i < n; i++) {
        const c = document.createElement('div'); c.className = 'cover'; c.style.top = (i * (SHEET.h + GAP) - GAP - mb) + 'px'; c.style.height = G + 'px';
        c.innerHTML = `<div class="strip" style="top:${mb}px"></div>`; paper.append(c);
      }
      for (let i = 0; i < n; i++) for (const [id, top] of [['h', true], ['f', false]]) {
        const d = area(i ? id : id + '1', i + 1); if (!d) continue;
        d.querySelectorAll('.np').forEach(e => e.textContent = n);
        d.style.left = ml + 'px'; paper.append(d);
        const at = i * (SHEET.h + GAP);
        d.style.top = (top ? at + SHEET.edge[0] : at + SHEET.h - SHEET.edge[1] - d.offsetHeight) + 'px';
      }
    }
    place();
  }
  const later = () => { clearTimeout(timer); timer = setTimeout(paginate, 350); };

  function wrapTables() {
    for (const t of doc.querySelectorAll(':scope>table')) {
      const w = document.createElement('div'); w.className = 'tw'; t.before(w); w.append(t);
      if (t.style.marginLeft === 'auto') t.classList.add('mid');
    }
  }

  let shownPage = '';
  function place() {
    const v = window.visualViewport, middle = v ? v.pageTop + v.height / 2 : scrollY + innerHeight / 2;
    const now = Math.min(pages, Math.max(1, Math.floor((middle - 8) / (SHEET.h + GAP)) + 1)) + '/' + pages;
    if (now !== shownPage) { shownPage = now; host('page', now); }
  }

  // ---- what the text looks like ----

  const hexOf = c => { const m = c.match(/[\d.]+/g); return !m || (m.length > 3 && +m[3] === 0) ? '' : m.slice(0, 3).map(v => (+v).toString(16).padStart(2, '0')).join('').toUpperCase(); };
  function look(e, p) {
    const s = getComputedStyle(e); let u = 0, x = 0, h = '';
    for (let n = e; n && n !== p.parentNode; n = n.parentNode) {
      const c = n === e ? s : getComputedStyle(n), d = c.textDecorationLine || '';
      if (d.includes('underline')) u = 1;
      if (d.includes('line-through')) x = 1;
      if (!h && n !== p) h = hexOf(c.backgroundColor);
    }
    return { b: +s.fontWeight >= 600 ? 1 : 0, i: s.fontStyle === 'italic' ? 1 : 0, u, x, z: Math.round(parseFloat(s.fontSize) * 1.5) / 2, c: hexOf(s.color), h };
  }
  const KEYS = ['b', 'i', 'u', 'x', 'z', 'c', 'h'];
  const isDelta = (a, base) => KEYS.map(k => a[k] === base[k] ? null : a[k]);

  const origRun = {}, origPara = {}, origText = {};
  let baseLook = null;

  /** The pieces of a paragraph: text with its source run, or a whole thing such as a picture. */
  function pieces(p) {
    const out = [], base = look(p, p), seen = new Map();
    const size = e => { const sup = e.closest('[style*="vertical-align"]'); return sup && p.contains(sup) ? 0 : 1; };
    (function walk(n, r, parent) {
      for (let c = n.firstChild; c; c = c.nextSibling) {
        if (c.nodeType === 3) {
          const t = c.data.replace(/[\u200B\uFEFF]/g, ''); if (!t) continue;
          if (!seen.has(parent)) { const l = look(parent, p); if (!size(parent)) l.z = base.z; seen.set(parent, l); }
          out.push({ r, t, l: seen.get(parent) });
        } else if (c.nodeType !== 1 || c.classList.contains('pg')) continue;
        else if (c.dataset.o) out.push({ o: c.dataset.r });
        else if (c.tagName === 'BR') out.push({ r, t: '\n', l: look(parent, p), br: 1 });
        else if (c.tagName === 'I' && (c.className === 'dot' || c.className === 'blank')) out.push({ r, t: '\t', l: look(parent, p) });
        else walk(c, c.dataset.r !== undefined ? c.dataset.r : r, c);
      }
    })(p, undefined, p);
    if (out.length && out[out.length - 1].br) out.pop(); // the one that only keeps an empty line open
    return { base, list: out };
  }

  const paraOf = n => { while (n && n !== doc) { if (n.nodeType === 1 && n.tagName === 'P') return n; n = n.parentNode; } return null; };
  const alignOf = p => { const a = getComputedStyle(p).textAlign; return a === 'start' ? 'left' : a; };
  const signature = (q, p) => JSON.stringify(q.list.map(x => x.o !== undefined ? ['o', x.o] : [x.r, x.t, isDelta(x.l, q.base)])) + alignOf(p) + '|' + (p.dataset.s || '') + '|' + (p.dataset.n || '');

  function remember() {
    for (const p of doc.querySelectorAll('p[data-p]')) {
      if (p.closest('[data-o]')) continue;
      const q = pieces(p), id = p.dataset.p;
      origText[id] = signature(q, p); origPara[id] = { a: alignOf(p), s: p.dataset.s || '', n: p.dataset.n || '' };
      for (const x of q.list) if (x.r !== undefined && !origRun[x.r]) origRun[x.r] = isDelta(x.l, q.base);
    }
  }

  // ---- for saving ----

  const esc = t => t.replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\uFFFE\uFFFF]/g, '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  const none = [null, null, null, null, null, null, null];

  function paraXml(p) {
    const q = pieces(p), id = p.dataset.p, old = origPara[id] || { a: 'left', s: '', n: '' };
    let b = p.dataset.b || '';
    const mark = b === 'b' ? p.previousElementSibling : p.nextElementSibling;
    const lost = b && !(mark && mark.className === 'brk' && mark.dataset.k === b);
    if (lost) b = '';
    const same = id !== undefined && !lost && origText[id] === signature(q, p);
    let x = `<p${id !== undefined ? ` i="${id}"` : ''}${same ? ' same="1"' : ''}${b ? ` b="${b}"` : ''}`;
    if (alignOf(p) !== old.a) x += ` a="${alignOf(p)}"`;
    if ((p.dataset.s || '') !== old.s) x += ` s="${esc(p.dataset.s || '')}"`;
    if ((p.dataset.n || '') !== old.n) x += ` n="${esc(p.dataset.n || '')}"`;
    x += '>';
    // a changed paragraph that is there twice still needs its pieces for the second one
    let last = '', text = '';
    const flush = () => { if (text) x += last + esc(text) + '</r>'; text = ''; };
    for (const e of q.list) {
      if (e.o !== undefined) { flush(); last = ''; x += `<o i="${e.o}"/>`; continue; }
      const now = isDelta(e.l, q.base), was = e.r !== undefined && origRun[e.r] || none;
      let open = '<r' + (e.r !== undefined ? ` i="${e.r}"` : '');
      KEYS.forEach((k, i) => { if (now[i] !== was[i]) open += ` ${k === 'i' ? 'it' : k}="${e.l[k]}"`; });
      open += '>';
      if (open !== last) { flush(); last = open; }
      text += e.t;
    }
    flush();
    return x + '</p>';
  }

  function boxXml(box) {
    let x = '', loose = null;
    const close = () => { if (loose) { x += paraXml(loose); loose = null; } };
    for (const c of box.childNodes) {
      if (c.nodeType === 1 && c.classList.contains('pg')) continue;
      const block = c.nodeType === 1 && /^(P|DIV|TABLE|UL|OL|H\d)$/.test(c.tagName);
      if (!block) { if (c.nodeType === 1 || c.data.trim()) { loose = loose || document.createElement('p'); loose.append(c.cloneNode(true)); } continue; }
      close();
      if (c.tagName === 'P') x += paraXml(c);
      else if (c.className === 'brk') { if (c.dataset.p !== undefined) x += `<p i="${c.dataset.p}" same="1"></p>`; else if (c.dataset.k === 'new') x += '<b/>'; }
      else if (c.tagName === 'TABLE') x += tableXml(c);
      else x += boxXml(c);
    }
    close();
    return x;
  }

  function tableXml(t) {
    if (t.dataset.t === undefined) return '';
    let x = `<t i="${t.dataset.t}">`;
    for (const r of t.rows) for (const c of r.cells) if (c.dataset.c !== undefined) x += `<c i="${c.dataset.c}">${boxXml(c)}</c>`;
    return x + '</t>';
  }

  // ---- undo: whole versions of the page, as the browser's own undo does not know about styles and lists ----

  const past = [], future = []; let typing = 0;
  const sources = [];
  const pathOf = (n, o) => { const a = [o]; while (n !== doc) { const p = n.parentNode; if (!p) return null; a.unshift([...p.childNodes].indexOf(n)); n = p; } return a; };
  const nodeAt = a => { let n = doc; for (const i of a.slice(0, -1)) n = n.childNodes[i] || n; const max = n.nodeType === 3 ? n.length : n.childNodes.length; return [n, Math.min(a[a.length - 1], max)]; };
  function version() {
    const s = getSelection(); let at = null;
    if (s.rangeCount && doc.contains(s.anchorNode) && doc.contains(s.focusNode)) at = [pathOf(s.anchorNode, s.anchorOffset), pathOf(s.focusNode, s.focusOffset)];
    return { html: doc.innerHTML.replace(/ src="data:[^"]*"/g, ''), at };
  }
  let current = null;
  function commit() {
    clearTimeout(typing); typing = 0;
    const v = version();
    if (current && v.html === current.html) { current = v; return; }
    if (current) { past.push(current); future.length = 0; }
    let size = 0; for (let i = past.length - 1; i >= 0; i--) { size += past[i].html.length; if (size > 3e7 || past.length - i > 200) { past.splice(0, i); break; } }
    current = v; report();
  }
  function show(v) {
    doc.innerHTML = v.html; doc.querySelectorAll('img[data-src]').forEach(i => i.src = sources[i.dataset.src]);
    current = v;
    if (v.at && v.at[0] && v.at[1]) { const a = nodeAt(v.at[0]), b = nodeAt(v.at[1]); getSelection().setBaseAndExtent(a[0], a[1], b[0], b[1]); }
    touched(); report();
  }

  // ---- editing ----

  function touched() { if (!changed) { changed = true; host('changed', 1); } later(); }

  const chosen = () => {
    const s = getSelection(); if (!s.rangeCount || !doc.contains(s.anchorNode)) return [];
    const r = s.getRangeAt(0), all = [...doc.querySelectorAll('p')].filter(p => r.intersectsNode(p) && !p.closest('[data-o]'));
    // a selection that ends before the first letter of a paragraph does not mean that paragraph
    if (all.length > 1 && r.endOffset === 0) { const last = all[all.length - 1]; if (last.contains(r.endContainer) && !r.endContainer.previousSibling) all.pop(); }
    return all.length ? all : [paraOf(s.anchorNode)].filter(Boolean);
  };

  function setStyle(p, id) {
    const st = STYLES.find(s => s.id === id); if (!st) return;
    const align = p.style.textAlign; p.setAttribute('style', st.css); if (align) p.style.textAlign = align;
    if (id === STYLES.normal) p.removeAttribute('data-s'); else p.dataset.s = id;
    if (p.dataset.n) listLook(p);
  }
  STYLES.normal = (STYLES.find(s => s.name === 'Normal') || {}).id;

  function listLook(p) { if (!p.style.marginLeft || parseFloat(p.style.marginLeft) < 5) { p.style.marginLeft = '36pt'; p.style.textIndent = '-18pt'; } }
  function setList(kind) {
    const all = chosen(); if (!all.length) return;
    const isKind = p => { const l = p.dataset.n && LISTS[p.dataset.n], v = l && l.l[+p.dataset.l || 0]; return v && (v[0] === 'bullet') === (kind === 'b'); };
    if (all.every(isKind)) { all.forEach(endList); renumber(); return; }
    const before = all[0].previousElementSibling, after = all[all.length - 1].nextElementSibling;
    let id = [before, after].filter(e => e && e.tagName === 'P' && isKind(e)).map(e => e.dataset.n)[0];
    if (!id) { id = `new-${kind}${++newLists}`; LISTS[id] = { g: id, l: { 0: kind === 'b' ? ['bullet', '\u2022', 1] : ['decimal', '%1.', 1] } }; }
    for (const p of all) { p.dataset.n = id; p.dataset.l = 0; p.dataset.m = ''; p.className = kind === 'b' ? 'kb' : 'kn'; listLook(p); }
    renumber();
  }
  function endList(p) { for (const k of ['n', 'l', 'm']) delete p.dataset[k]; p.className = ''; p.style.marginLeft = ''; p.style.textIndent = ''; }

  const ROMAN = [[1000, 'm'], [900, 'cm'], [500, 'd'], [400, 'cd'], [100, 'c'], [90, 'xc'], [50, 'l'], [40, 'xl'], [10, 'x'], [9, 'ix'], [5, 'v'], [4, 'iv'], [1, 'i']];
  function number(n, f) {
    if (f.endsWith('Letter')) { const t = n < 1 ? '' + n : String.fromCharCode(97 + (n - 1) % 26).repeat(Math.min(5, Math.floor((n - 1) / 26) + 1)); return f[0] === 'u' ? t.toUpperCase() : t; }
    if (f.endsWith('Roman')) { let t = ''; for (const [v, s] of ROMAN) while (n >= v) { t += s; n -= v; } return f[0] === 'u' ? t.toUpperCase() : t; }
    if (f === 'decimalZero') return ('' + n).padStart(2, '0');
    if (f === 'ordinal') return n + (n % 100 > 10 && n % 100 < 14 ? 'th' : ['th', 'st', 'nd', 'rd'][n % 10] || 'th');
    return '' + n;
  }
  function renumber() {
    const counts = {};
    for (const p of doc.querySelectorAll('p[data-n]')) {
      if (p.closest('[data-o]')) continue;
      const list = LISTS[p.dataset.n], k = +p.dataset.l || 0, l = list && list.l[k]; if (!l) continue;
      const c = counts[list.g] = counts[list.g] || Array(10).fill(-1);
      c[k] = c[k] < 0 ? l[2] : c[k] + 1; c.fill(-1, k + 1);
      const space = / $/.test(p.dataset.m) && l[0] !== 'bullet' ? ' ' : '';
      const m = l[0] === 'none' ? '' : l[0] === 'bullet' ? l[1] : l[1].replace(/%(\d)/g, (_, d) => { const o = list.l[d - 1]; return number(c[d - 1] < 0 ? (o ? o[2] : 1) : c[d - 1], o ? o[0] : 'decimal'); }) + space;
      if (p.dataset.m !== m) p.dataset.m = m;
    }
  }

  /** The browser only knows seven sizes; its largest stands in for the one that is wanted. */
  function setSize(pt) {
    document.execCommand('styleWithCSS', false, true); document.execCommand('fontSize', false, '7');
    doc.querySelectorAll('[style*="xxx-large"]').forEach(e => e.style.fontSize = pt + 'pt');
    doc.querySelectorAll('font[size]').forEach(e => { e.removeAttribute('size'); e.style.fontSize = pt + 'pt'; });
    wanted = getSelection().isCollapsed ? pt : 0;
  }
  let wanted = 0; // a size chosen before typing

  const here = () => { const s = getSelection(); if (!s.rangeCount) return null; let n = s.anchorNode; if (n && n.nodeType === 1 && n.childNodes[s.anchorOffset]) n = n.childNodes[s.anchorOffset]; if (n && n.nodeType === 3) n = n.parentNode; return n && doc.contains(n) && n !== doc ? n : null; };

  let told = '';
  function report() {
    const e = here(), p = e && paraOf(e); let o = { undo: past.length > 0, redo: future.length > 0 };
    if (p) {
      const l = look(e, p), q = c => { try { return document.queryCommandState(c); } catch (_) { return false; } };
      const list = p.dataset.n && LISTS[p.dataset.n], lv = list && list.l[+p.dataset.l || 0];
      const st = STYLES.find(s => s.id === (p.dataset.s || STYLES.normal));
      o = { ...o, b: q('bold'), i: q('italic'), u: q('underline'), x: q('strikeThrough'), size: wanted || l.z, color: l.c, align: alignOf(p), list: lv ? (lv[0] === 'bullet' ? 'b' : 'n') : '', style: st ? st.name : '' };
    }
    const t = JSON.stringify(o); if (t !== told) { told = t; host('state', t); }
  }

  const COMMANDS = {
    bold: () => document.execCommand('bold'), italic: () => document.execCommand('italic'), underline: () => document.execCommand('underline'), strike: () => document.execCommand('strikeThrough'),
    color: v => document.execCommand('foreColor', false, v), highlight: v => document.execCommand('hiliteColor', false, v || 'transparent'),
    align: v => chosen().forEach(p => p.style.textAlign = v),
    size: v => setSize(+v),
    bullets: () => setList('b'), numbers: () => setList('n'),
    style: v => { const s = STYLES.find(x => x.name === v); if (s) chosen().forEach(p => setStyle(p, s.id)); },
    break: () => {
      const p = paraOf(here()); if (!p || p.parentNode !== doc) return;
      document.execCommand('insertParagraph');
      const q = paraOf(here()) || p, b = document.createElement('div'); b.className = 'brk'; b.dataset.k = 'new'; b.contentEditable = 'false'; q.before(b);
    }
  };

  doc.addEventListener('beforeinput', e => {
    if (e.inputType === 'historyUndo' || e.inputType === 'historyRedo') { e.preventDefault(); api.run(e.inputType === 'historyUndo' ? 'undo' : 'redo'); return; }
    const p = paraOf(here());
    if (e.inputType === 'deleteContentBackward' && p && p.dataset.n && e.cancelable && getSelection().isCollapsed) {
      // the delete key in front of a list line takes the bullet or number away first
      const r = document.createRange(), s = getSelection(); r.selectNodeContents(p); r.setEnd(s.focusNode, s.focusOffset);
      if (!r.toString().replace(/\u200B/g, '')) { e.preventDefault(); endList(p); renumber(); commit(); touched(); }
      return;
    }
    if (e.inputType === 'insertParagraph' && p) {
      // Enter on an empty list line ends the list
      if (p.dataset.n && !p.textContent.replace(/[\u200B\s]/g, '') && !p.querySelector('[data-o]')) { e.preventDefault(); endList(p); renumber(); commit(); touched(); return; }
      const r = getSelection().getRangeAt(0).cloneRange(); r.selectNodeContents(p); r.setStart(getSelection().focusNode, getSelection().focusOffset);
      const st = STYLES.find(s => s.id === p.dataset.s), atEnd = !r.toString().replace(/\u200B/g, '');
      setTimeout(() => {
        const q = paraOf(here()); if (!q || q === p) return;
        q.removeAttribute('data-b'); q.removeAttribute('data-lock');
        if (st && atEnd && STYLES.normal) { setStyle(q, STYLES.normal); q.querySelectorAll('[data-r]').forEach(x => { x.removeAttribute('data-r'); x.removeAttribute('style'); }); }
        renumber(); commit(); touched();
      });
    }
  });
  doc.addEventListener('input', () => {
    if (wanted) { const s = wanted; doc.querySelectorAll('[style*="xxx-large"]').forEach(e => e.style.fontSize = s + 'pt'); wanted = 0; }
    if (!doc.firstElementChild) doc.innerHTML = '<p><br></p>';
    renumber(); touched(); report();
    clearTimeout(typing); typing = setTimeout(commit, 700);
  });
  // only the words of what is pasted: other programs' formatting can't be written into the file
  doc.addEventListener('paste', e => { e.preventDefault(); const t = (e.clipboardData || {}).getData ? e.clipboardData.getData('text/plain') : ''; if (t) insert(t); });
  doc.addEventListener('drop', e => e.preventDefault());
  function insert(t) { t.replace(/\r/g, '').split('\n').forEach((line, i) => { if (i) document.execCommand('insertParagraph'); if (line) document.execCommand('insertText', false, line); }); }
  document.addEventListener('selectionchange', () => { if (editable) { if (!getSelection().isCollapsed) wanted = 0; report(); } });
  addEventListener('scroll', place); if (window.visualViewport) { visualViewport.addEventListener('scroll', place); visualViewport.addEventListener('resize', place); }

  const api = {
    edit(on) {
      editable = on; doc.contentEditable = on ? 'true' : 'false'; doc.classList.toggle('on', on);
      if (on) { document.execCommand('defaultParagraphSeparator', false, 'p'); document.execCommand('styleWithCSS', false, true); if (!current) current = version(); report(); } else getSelection().removeAllRanges();
    },
    run(name, value) {
      if (name === 'undo' || name === 'redo') {
        commit(); const [from, to] = name === 'undo' ? [past, future] : [future, past];
        if (from.length) { to.push(current); show(from.pop()); } return;
      }
      if (typing) commit();
      COMMANDS[name](value);
      if (wanted && name === 'size') { report(); return; }
      commit(); touched(); report();
    },
    insert,
    save() { if (typing) commit(); host('content', '<s><c>' + boxXml(doc) + '</c></s>'); },
    saved() { changed = false; },
    words() { const c = doc.cloneNode(true); c.querySelectorAll('.pg,.z').forEach(e => e.remove()); return [...c.querySelectorAll('p')].map(p => p.textContent).join('\n'); },
    spot: () => scrollY / Math.max(1, document.body.scrollHeight), go(f) { scrollTo(0, f * document.body.scrollHeight); },
    paginate, pages: () => pages
  };

  measureAreas();
  doc.querySelectorAll('[data-o],[data-lock],.brk').forEach(e => e.contentEditable = 'false');
  doc.querySelectorAll('img').forEach(i => { i.dataset.src = sources.length; sources.push(i.src); });
  if (!doc.firstElementChild) doc.innerHTML = '<p><br></p>';
  remember();
  paginate();
  Promise.all([...document.images].map(i => i.complete ? 0 : new Promise(r => i.onload = i.onerror = r))).then(() => { paginate(); host('ready', JSON.stringify(STYLES.map(s => s.name))); });
  return api;
})();
