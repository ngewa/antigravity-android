/**
 * core/termux-bridge.js - mounts the native "Termux Integration" section inside
 * Settings -> Application (#agy-settings-termux-section) directly beneath
 * #agy-settings-backup-section, backed by com.agy.termux.*.
 *
 * Opt-in only. When enabled, tools that are NOT installed natively (php, python,
 * node, git, ...) are forwarded to Termux; a native install always wins.
 */

var lastTermuxState = { enabled: false, state: 'NOT_INSTALLED', version: '', hint: '', tools: [] };
var termuxPollTimer = null;

function readNativeTermuxState() {
  try {
    if (window.Android && typeof window.Android.getTermuxStateJson === 'function') {
      var raw = window.Android.getTermuxStateJson();
      if (raw) {
        var parsed = JSON.parse(raw);
        if (parsed && typeof parsed.state === 'string') {
          lastTermuxState = parsed;
        }
      }
    }
  } catch (e) {
    warn('termux.getState', e);
  }
  return lastTermuxState;
}

function refreshTermuxState() {
  readNativeTermuxState();
  scheduleUpdaterDomSync();
}

/** Re-read status for ~30 s (permission dialog / Termux settings change happen outside the page). */
function pollTermuxStateBriefly() {
  if (termuxPollTimer) clearInterval(termuxPollTimer);
  var ticks = 0;
  termuxPollTimer = setInterval(function() {
    refreshTermuxState();
    ticks++;
    if (ticks >= 30 || lastTermuxState.state === 'READY') {
      clearInterval(termuxPollTimer);
      termuxPollTimer = null;
    }
  }, 1000);
}

function termuxSourceLabel(src) {
  if (src === 'native') return 'native';
  if (src === 'termux') return 'Termux';
  return '—';
}

function termuxStateBadge(st) {
  if (!st.enabled) return 'Off';
  if (st.state === 'READY') return 'Connected';
  if (st.state === 'PERMISSION_MISSING') return 'Permission needed';
  return 'Termux not found';
}

function renderSettingsTermuxSection() {
  if (typeof document === 'undefined') return;
  var container = document.getElementById('agy-application-settings-anchor');
  if (!container) return;

  var backupSec = document.getElementById('agy-settings-backup-section');
  var sec = document.getElementById('agy-settings-termux-section');
  if (!sec) {
    sec = document.createElement('div');
    sec.id = 'agy-settings-termux-section';
    sec.className = 'space-y-2';

    var hdrWrap = document.createElement('div');
    hdrWrap.className = 'flex flex-col gap-1';
    var h3 = document.createElement('h3');
    h3.className = 'm-0 font-medium';
    h3.textContent = 'Termux Integration';
    hdrWrap.appendChild(h3);

    var card = document.createElement('div');
    card.className = 'agy-card bg-transparent rounded-xl border border-border overflow-hidden divide-y divide-border';

    // Row 1: toggle + status badge + permission button
    var topRow = document.createElement('div');
    topRow.className = 'py-2.5 px-3 w-full bg-transparent flex flex-wrap justify-between gap-3 items-center';

    var left = document.createElement('div');
    left.className = 'flex-1 min-w-[200px] flex flex-col gap-0.5';

    var titleLine = document.createElement('div');
    titleLine.className = 'flex items-center gap-1.5 flex-wrap';
    var labelSpan = document.createElement('span');
    labelSpan.textContent = 'Use Termux for php, python, node, git';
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
    permBtn.textContent = 'Grant permission';
    permBtn.style.display = 'none';
    permBtn.addEventListener('click', function() {
      try {
        if (window.Android && typeof window.Android.requestTermuxPermission === 'function') {
          window.Android.requestTermuxPermission();
          pollTermuxStateBriefly();
        }
      } catch (e) {
        warn('termux.requestPermission', e);
      }
    });

    var toggleWrap = createScopeCheckbox(
      'agy-termux-opt-enabled',
      'agy-termux-opt-enabled-lbl',
      'Enable',
      !!lastTermuxState.enabled,
      function() {
        var el = document.getElementById('agy-termux-opt-enabled');
        var on = el ? !!el.checked : false;
        lastTermuxState.enabled = on;
        scheduleUpdaterDomSync();
        try {
          if (window.Android && typeof window.Android.setTermuxEnabled === 'function') {
            window.Android.setTermuxEnabled(on);
          }
        } catch (e) {
          warn('termux.setEnabled', e);
        }
        setTimeout(refreshTermuxState, 400);
        if (on) pollTermuxStateBriefly();
      }
    );

    btnGroup.appendChild(permBtn);
    btnGroup.appendChild(toggleWrap);
    topRow.appendChild(left);
    topRow.appendChild(btnGroup);

    // Row 2: where each tool currently runs + limitations
    var bottomRow = document.createElement('div');
    bottomRow.className = 'py-2 px-3 w-full bg-transparent flex flex-col gap-1.5';
    var toolsLine = document.createElement('span');
    toolsLine.id = 'agy-settings-termux-tools';
    toolsLine.className = 'text-xs text-muted-foreground';
    var note = document.createElement('span');
    note.className = 'text-xs text-muted-foreground opacity-80';
    note.textContent = 'A natively installed tool always takes priority. Termux runs are not streamed (output appears when the command ends), have no stdin, and need the project in shared storage.';
    bottomRow.appendChild(toolsLine);
    bottomRow.appendChild(note);

    card.appendChild(topRow);
    card.appendChild(bottomRow);
    sec.appendChild(hdrWrap);
    sec.appendChild(card);

    // refresh when the user comes back from the permission dialog / Termux
    window.addEventListener('focus', refreshTermuxState);
  }

  // keep the section directly after the backup section
  var validBackup = (backupSec && backupSec.parentElement === container) ? backupSec : null;
  if (validBackup) {
    if (sec.parentElement !== container || sec.previousSibling !== validBackup) {
      container.insertBefore(sec, validBackup.nextSibling);
    }
  } else if (sec.parentElement !== container) {
    container.appendChild(sec);
  }

  var st = lastTermuxState || {};
  var descEl = document.getElementById('agy-settings-termux-desc');
  var badgeEl = document.getElementById('agy-settings-termux-badge');
  var toolsEl = document.getElementById('agy-settings-termux-tools');
  var permEl = document.getElementById('agy-settings-termux-perm-btn');
  var enEl = document.getElementById('agy-termux-opt-enabled');
  if (!descEl || !badgeEl || !toolsEl || !permEl || !enEl) return;

  if (enEl.checked !== !!st.enabled) enEl.checked = !!st.enabled;
  setTextIfChanged(badgeEl, termuxStateBadge(st));

  var problem = st.enabled && st.state !== 'READY';
  var text;
  if (!st.enabled) {
    text = 'Off. Antigravity uses its own runtime only.';
  } else if (st.state === 'READY') {
    text = 'Termux ' + (st.version || '') + ' · ' + (st.hint || '');
  } else {
    text = st.hint || '';
  }
  setTextIfChanged(descEl, text);
  setClassIfChanged(descEl, problem ? 'text-sm text-destructive' : 'text-sm text-muted-foreground');

  var showPerm = !!st.enabled && st.state === 'PERMISSION_MISSING';
  var wantDisplay = showPerm ? '' : 'none';
  if (permEl.style.display !== wantDisplay) permEl.style.display = wantDisplay;
  setClassIfChanged(permEl, 'px-3 py-1.5 rounded-full text-xs font-medium bg-secondary text-secondary-foreground hover:opacity-90 border border-border cursor-pointer');

  var parts = [];
  var tools = st.tools || [];
  for (var i = 0; i < tools.length; i++) {
    parts.push(tools[i].name + ': ' + termuxSourceLabel(tools[i].source));
  }
  setTextIfChanged(toolsEl, parts.length ? parts.join(' · ') : '');
}

readNativeTermuxState();
