/**
 * core/termux-bridge.js - "Termux Integration" section in Settings -> Application
 * (#agy-settings-termux-section), backed by com.agy.termux.*.
 *
 * Opt-in only. When enabled, tools that are NOT installed natively (php, python,
 * node, git, ...) are forwarded to Termux; a native install always wins.
 *
 * Fully self-contained on purpose (own scope, own helpers, own MutationObserver,
 * no edits to updater-bridge.js): upstream edits that file's section list in
 * almost every release, so touching it here would conflict on every sync.
 * The section is kept as the LAST child of the settings anchor, which never
 * fights with upstream sections that position themselves after a named sibling.
 */
(function() {
  var ANCHOR_ID = 'agy-application-settings-anchor';
  var SECTION_ID = 'agy-settings-termux-section';

  var state = { enabled: false, state: 'NOT_INSTALLED', version: '', hint: '', tools: [] };
  var pollTimer = null;
  var queued = false;

  function tmxWarn(where, e) {
    try { console.warn('[agy-termux] ' + where, e); } catch (_) {}
  }

  function tr(text) {
    return (typeof window.__agTranslateString === 'function') ? window.__agTranslateString(text) : text;
  }

  function setText(el, text) {
    var t = tr(text);
    if (el && el.textContent !== t) el.textContent = t;
  }

  function setClass(el, cls) {
    if (el && el.className !== cls) el.className = cls;
  }

  function makeCheckbox(id, labelId, labelText, checked, onChange) {
    var lbl = document.createElement('label');
    lbl.setAttribute('for', id);
    lbl.className = 'inline-flex items-center gap-2 text-xs select-none cursor-pointer py-1 pr-2';
    var inp = document.createElement('input');
    inp.type = 'checkbox';
    inp.id = id;
    inp.checked = !!checked;
    inp.style.cssText = 'width:15px;height:15px;accent-color:#3b82f6;cursor:pointer;margin:0;';
    inp.addEventListener('change', onChange);
    var span = document.createElement('span');
    span.id = labelId;
    span.textContent = tr(labelText);
    lbl.appendChild(inp);
    lbl.appendChild(span);
    return lbl;
  }

  function readNative() {
    try {
      if (window.Android && typeof window.Android.getTermuxStateJson === 'function') {
        var raw = window.Android.getTermuxStateJson();
        if (raw) {
          var parsed = JSON.parse(raw);
          if (parsed && typeof parsed.state === 'string') state = parsed;
        }
      }
    } catch (e) {
      tmxWarn('getState', e);
    }
    return state;
  }

  function scheduleRender() {
    if (queued) return;
    queued = true;
    var raf = window.requestAnimationFrame || function(fn) { return setTimeout(fn, 16); };
    raf(function() {
      queued = false;
      try { render(); } catch (e) { tmxWarn('render', e); }
    });
  }

  function refresh() {
    readNative();
    scheduleRender();
  }

  /** Re-read for ~30 s: the permission dialog / Termux settings change outside the page. */
  function pollBriefly() {
    if (pollTimer) clearInterval(pollTimer);
    var ticks = 0;
    pollTimer = setInterval(function() {
      refresh();
      ticks++;
      if (ticks >= 30 || state.state === 'READY') {
        clearInterval(pollTimer);
        pollTimer = null;
      }
    }, 1000);
  }

  function sourceLabel(src) {
    if (src === 'native') return 'native';
    if (src === 'termux') return 'Termux';
    return '—';
  }

  function badgeText(st) {
    if (!st.enabled) return 'Off';
    if (st.state === 'READY') return 'Connected';
    if (st.state === 'PERMISSION_MISSING') return 'Permission needed';
    return 'Termux not found';
  }

  function buildSection() {
    var sec = document.createElement('div');
    sec.id = SECTION_ID;
    sec.className = 'space-y-2';

    var hdrWrap = document.createElement('div');
    hdrWrap.className = 'flex flex-col gap-1';
    var h3 = document.createElement('h3');
    h3.className = 'm-0 font-medium';
    h3.textContent = tr('Termux Integration');
    hdrWrap.appendChild(h3);

    var card = document.createElement('div');
    card.className = 'agy-card bg-transparent rounded-xl border border-border overflow-hidden divide-y divide-border';

    var topRow = document.createElement('div');
    topRow.className = 'py-2.5 px-3 w-full bg-transparent flex flex-wrap justify-between gap-3 items-center';

    var left = document.createElement('div');
    left.className = 'flex-1 min-w-[200px] flex flex-col gap-0.5';

    var titleLine = document.createElement('div');
    titleLine.className = 'flex items-center gap-1.5 flex-wrap';
    var labelSpan = document.createElement('span');
    labelSpan.textContent = tr('Use Termux for php, python, node, git');
    var badge = document.createElement('span');
    badge.id = 'agy-settings-termux-badge';
    badge.className = 'text-[10px] font-semibold leading-none bg-secondary text-secondary-foreground px-1.5 py-0.5 rounded-full select-none border border-border';
    titleLine.appendChild(labelSpan);
    titleLine.appendChild(badge);

    var desc = document.createElement('span');
    desc.id = 'agy-settings-termux-desc';
    desc.className = 'text-sm text-muted-foreground';

    left.appendChild(titleLine);
    left.appendChild(desc);

    var btnGroup = document.createElement('div');
    btnGroup.className = 'flex items-center gap-2 flex-wrap shrink-0';

    var permBtn = document.createElement('button');
    permBtn.id = 'agy-settings-termux-perm-btn';
    permBtn.type = 'button';
    permBtn.textContent = tr('Grant permission');
    permBtn.style.display = 'none';
    permBtn.addEventListener('click', function() {
      try {
        if (window.Android && typeof window.Android.requestTermuxPermission === 'function') {
          window.Android.requestTermuxPermission();
          pollBriefly();
        }
      } catch (e) {
        tmxWarn('requestPermission', e);
      }
    });

    var toggle = makeCheckbox('agy-termux-opt-enabled', 'agy-termux-opt-enabled-lbl', 'Enable', !!state.enabled, function() {
      var el = document.getElementById('agy-termux-opt-enabled');
      var on = el ? !!el.checked : false;
      state.enabled = on;
      scheduleRender();
      try {
        if (window.Android && typeof window.Android.setTermuxEnabled === 'function') {
          window.Android.setTermuxEnabled(on);
        }
      } catch (e) {
        tmxWarn('setEnabled', e);
      }
      setTimeout(refresh, 400);
      if (on) pollBriefly();
    });

    btnGroup.appendChild(permBtn);
    btnGroup.appendChild(toggle);
    topRow.appendChild(left);
    topRow.appendChild(btnGroup);

    var bottomRow = document.createElement('div');
    bottomRow.className = 'py-2 px-3 w-full bg-transparent flex flex-col gap-1.5';
    var toolsLine = document.createElement('span');
    toolsLine.id = 'agy-settings-termux-tools';
    toolsLine.className = 'text-xs text-muted-foreground';
    var note = document.createElement('span');
    note.className = 'text-xs text-muted-foreground opacity-80';
    note.textContent = tr('A natively installed tool always takes priority. Termux runs are not streamed (output appears when the command ends), have no stdin, and need the project in shared storage.');
    bottomRow.appendChild(toolsLine);
    bottomRow.appendChild(note);

    card.appendChild(topRow);
    card.appendChild(bottomRow);
    sec.appendChild(hdrWrap);
    sec.appendChild(card);
    return sec;
  }

  function render() {
    if (typeof document === 'undefined') return;
    var container = document.getElementById(ANCHOR_ID);
    if (!container) return;

    var sec = document.getElementById(SECTION_ID);
    if (!sec) sec = buildSection();

    // Always last: upstream sections attach after a named sibling, so being the
    // last child never triggers a re-insert tug-of-war with them.
    if (sec.parentElement !== container || container.lastElementChild !== sec) {
      container.appendChild(sec);
    }

    var st = state || {};
    var descEl = document.getElementById('agy-settings-termux-desc');
    var badgeEl = document.getElementById('agy-settings-termux-badge');
    var toolsEl = document.getElementById('agy-settings-termux-tools');
    var permEl = document.getElementById('agy-settings-termux-perm-btn');
    var enEl = document.getElementById('agy-termux-opt-enabled');
    if (!descEl || !badgeEl || !toolsEl || !permEl || !enEl) return;

    if (enEl.checked !== !!st.enabled) enEl.checked = !!st.enabled;
    setText(badgeEl, badgeText(st));

    var problem = st.enabled && st.state !== 'READY';
    var text;
    if (!st.enabled) {
      text = 'Off. Antigravity uses its own runtime only.';
    } else if (st.state === 'READY') {
      text = 'Termux ' + (st.version || '') + ' · ' + (st.hint || '');
    } else {
      text = st.hint || '';
    }
    setText(descEl, text);
    setClass(descEl, problem ? 'text-sm text-destructive' : 'text-sm text-muted-foreground');

    var wantDisplay = (st.enabled && st.state === 'PERMISSION_MISSING') ? '' : 'none';
    if (permEl.style.display !== wantDisplay) permEl.style.display = wantDisplay;
    setClass(permEl, 'px-3 py-1.5 rounded-full text-xs font-medium bg-secondary text-secondary-foreground hover:opacity-90 border border-border cursor-pointer');

    var parts = [];
    var tools = st.tools || [];
    for (var i = 0; i < tools.length; i++) {
      parts.push(tools[i].name + ': ' + sourceLabel(tools[i].source));
    }
    var line = parts.join(' · ');
    if (toolsEl.textContent !== line) toolsEl.textContent = line;
  }

  function isInsideOwnSection(node) {
    var cur = node;
    while (cur && cur !== document.body && cur !== document.documentElement) {
      if (cur.nodeType === 1 && cur.id === SECTION_ID) return true;
      cur = cur.parentNode;
    }
    return false;
  }

  function install() {
    readNative();
    window.addEventListener('focus', refresh);
    document.addEventListener('visibilitychange', function() {
      if (document.visibilityState === 'visible') refresh();
    });
    if (typeof MutationObserver !== 'undefined' && document.body) {
      var obs = new MutationObserver(function(mutations) {
        if (!mutations || !mutations.length) return;
        for (var i = 0; i < mutations.length; i++) {
          if (!isInsideOwnSection(mutations[i].target)) {
            scheduleRender();
            return;
          }
        }
      });
      obs.observe(document.body, { childList: true, subtree: true });
    }
    scheduleRender();
  }

  if (typeof document !== 'undefined') {
    if (document.body) {
      install();
    } else {
      document.addEventListener('DOMContentLoaded', install);
    }
  }
})();
