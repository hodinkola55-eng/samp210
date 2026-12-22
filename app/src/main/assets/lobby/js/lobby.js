(function (global) {
  'use strict';

  const DEFAULT_TG = 'https://t.me/GreenCityrolerp';
  const NICK_RE = /^[A-Za-z0-9_.\[\]()\-]{3,20}$/;
  const LOOSE_RP_RE = /^[A-Za-z]{2,10}[\s_][A-Za-z]{2,10}$/;

  const state = {
    nickname: '',
    uid: '',
    version: 'v0.8.7.0',
    hasCache: true,
    cacheSizeMb: 0,
    telegramUrl: DEFAULT_TG,
    serverTab: 'official',
    officialServers: [
      {
        id: '1',
        name: 'Москва',
        ip: '188.127.241.74',
        port: 3428,
        online: 0,
        maxOnline: 1000,
        ping: 0,
        badge: 'X2',
        queried: false,
        favorite: false
      }
    ],
    favoriteServers: [],
    selectedKey: '188.127.241.74:3428',
    stories: [],
    stats: { connected: false },
    settings: {
      preset: 2,
      atmosphere: 2,
      drawDistance: 85,
      fpsLimit: 60,
      chatLines: 9,
      androidKeyboard: true,
      autoAim: false,
      fpsCounter: false
    }
  };

  const $ = (id) => document.getElementById(id);

  const el = {
    btnVersionCheck: $('btnVersionCheck'),
    btnCacheChip: $('btnCacheChip'),
    cacheChipText: $('cacheChipText'),
    uidValue: $('uidValue'),
    btnCopyUid: $('btnCopyUid'),
    btnTg: $('btnTg'),

    nickInputWrap: $('nickInputWrap'),
    nickInput: $('nickInput'),
    nickStatusText: $('nickStatusText'),
    btnAutoFixNick: $('btnAutoFixNick'),
    btnClearNick: $('btnClearNick'),

    serverCard: $('serverCard'),
    btnOpenServers: $('btnOpenServers'),
    curServerName: $('curServerName'),
    curServerBonus: $('curServerBonus'),
    curServerDot: $('curServerDot'),
    curServerOnline: $('curServerOnline'),
    curServerPing: $('curServerPing'),
    curServerIp: $('curServerIp'),
    btnPlay: $('btnPlay'),
    btnPlayLabel: $('btnPlayLabel'),

    statsConnectedCard: $('statsConnectedCard'),
    statsEmptyCard: $('statsEmptyCard'),
    statLevel: $('statLevel'),
    statXpFill: $('statXpFill'),
    statXpText: $('statXpText'),
    statFamily: $('statFamily'),
    statCash: $('statCash'),
    profileMonogram: $('profileMonogram'),
    profileNickPreview: $('profileNickPreview'),
    statsStateText: $('statsStateText'),
    statsBonusText: $('statsBonusText'),
    btnStatsInfo: $('btnStatsInfo'),

    miniDot: $('miniDot'),
    miniStatusText: $('miniStatusText'),
    btnStories: $('btnStories'),
    storiesDot: $('storiesDot'),
    btnSupport: $('btnSupport'),
    btnSettings: $('btnSettings'),
    btnExit: $('btnExit'),

    serversGrid: $('serversGrid'),
    addFavForm: $('addFavForm'),
    favIpInput: $('favIpInput'),
    btnRefreshServers: $('btnRefreshServers'),
    storiesGrid: $('storiesGrid'),

    setDrawDist: $('setDrawDist'),
    valDrawDist: $('valDrawDist'),
    setAndroidKb: $('setAndroidKb'),
    setAutoAim: $('setAutoAim'),
    setFpsCounter: $('setFpsCounter'),
    settingsMetaLine: $('settingsMetaLine'),
    btnCheckUpdate: $('btnCheckUpdate'),
    btnReinstallCache: $('btnReinstallCache'),

    btnSupportCopyUid: $('btnSupportCopyUid'),
    btnSupportTg: $('btnSupportTg'),
    btnRefreshStats: $('btnRefreshStats'),
    btnConfirmExit: $('btnConfirmExit'),
    toastHost: $('toastHost')
  };

  function bridgeCall(method, ...args) {
    try {
      if (global.AndroidBridge && typeof global.AndroidBridge[method] === 'function') {
        return global.AndroidBridge[method](...args);
      }
    } catch (_) {}
    return null;
  }

  function srvKey(s) {
    return `${s.ip}:${s.port}`;
  }

  function getSelectedServer() {
    const all = state.officialServers.concat(state.favoriteServers);
    return all.find((s) => srvKey(s) === state.selectedKey) || state.officialServers[0] || all[0] || null;
  }

  function formatMoney(num) {
    const clean = Math.max(0, Math.floor(Number(num) || 0));
    return String(clean).replace(/\B(?=(\d{3})+(?!\d))/g, ' ') + ' ₽';
  }

  function toast(text, type = 'ok') {
    const node = document.createElement('div');
    node.className = 'toast' + (type === 'error' ? ' toast--error' : type === 'warn' ? ' toast--warn' : '');
    node.textContent = String(text || '');
    el.toastHost.appendChild(node);
    while (el.toastHost.children.length > 3) {
      el.toastHost.removeChild(el.toastHost.firstChild);
    }
    setTimeout(() => {
      node.style.opacity = '0';
      node.style.transition = 'opacity 0.22s ease';
      setTimeout(() => node.remove(), 240);
    }, 2300);
  }

  function copyText(text, okMsg) {
    if (!text) return;
    if (bridgeCall('copyText', text) !== null) {
      toast(okMsg);
      return;
    }
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(() => toast(okMsg)).catch(() => toast(text, 'warn'));
    } else {
      toast(text, 'warn');
    }
  }

  /* ---------- ВАЛИДАЦИЯ НИКА (совпадает с Config.NICK_PATTERN: 3–20) ---------- */
  function normalizeRpNick(raw) {
    const parts = String(raw || '').trim().replace(/\s+/g, '_').replace(/_+/g, '_').split('_');
    if (parts.length !== 2) return raw.trim();
    return parts.map((p) => (p ? p[0].toUpperCase() + p.slice(1).toLowerCase() : '')).join('_');
  }

  function validateNick(raw) {
    const nick = String(raw || '').trim();
    if (!nick) return { valid: false, status: 'invalid', msg: 'Введите ник (3–20 симв.)', suggestion: '' };
    if (nick.length < 3) return { valid: false, status: 'invalid', msg: 'Минимум 3 символа', suggestion: '' };
    if (nick.length > 20) return { valid: false, status: 'invalid', msg: 'Максимум 20 символов', suggestion: '' };
    if (LOOSE_RP_RE.test(nick) && nick !== normalizeRpNick(nick)) {
      const fixed = normalizeRpNick(nick);
      if (NICK_RE.test(fixed)) {
        return { valid: !nick.includes(' '), status: 'warn', msg: `Формат: ${fixed}`, suggestion: fixed };
      }
    }
    if (!NICK_RE.test(nick)) {
      return { valid: false, status: 'invalid', msg: 'Латиница, цифры и _ . - ( ) [ ]', suggestion: '' };
    }
    return { valid: true, status: 'ok', msg: 'Готов к входу', suggestion: '' };
  }

  let nickSuggestion = '';
  function updateNickUI(save) {
    const val = el.nickInput.value;
    state.nickname = val.trim();
    el.btnClearNick.classList.toggle('hidden', val.length === 0);

    const res = validateNick(val);
    nickSuggestion = res.suggestion;
    el.nickInputWrap.classList.remove('is-invalid', 'is-warn');
    if (res.status === 'invalid') el.nickInputWrap.classList.add('is-invalid');
    if (res.status === 'warn') el.nickInputWrap.classList.add('is-warn');
    el.nickStatusText.textContent = res.msg;
    el.btnAutoFixNick.classList.toggle('hidden', !res.suggestion);

    updateProfileEmptyCard();

    if (save && res.valid) {
      bridgeCall('saveNickname', state.nickname);
    }
    return res;
  }

  function computeMonogram(nick) {
    const clean = String(nick || '').trim();
    if (!clean) return 'GC';
    const parts = clean.split(/[_\s.]+/).filter(Boolean);
    if (parts.length >= 2) return (parts[0][0] + parts[1][0]).toUpperCase();
    return clean.slice(0, 2).toUpperCase();
  }

  function updateProfileEmptyCard() {
    el.profileMonogram.textContent = computeMonogram(state.nickname);
    el.profileNickPreview.textContent = state.nickname || 'Новый игрок';
    const srv = getSelectedServer();
    if (srv) {
      const b = srv.badge ? ` · ${srv.badge}` : '';
      el.statsBonusText.textContent = `Сервер ${srv.name}${b}`;
    }
  }

  /* ---------- РЕНДЕР СЕРВЕРОВ, СТАТИСТИКИ, НОВОСТЕЙ, НАСТРОЕК ---------- */
  function renderCurrentServer() {
    const srv = getSelectedServer();
    if (!srv) return;
    el.curServerName.textContent = String(srv.name || 'Москва').toUpperCase();
    const badge = String(srv.badge || '').trim();
    el.curServerBonus.textContent = badge;
    el.curServerBonus.classList.toggle('hidden', !badge);

    el.curServerOnline.textContent = `${srv.online || 0} / ${srv.maxOnline || 1000} онлайн`;
    el.curServerPing.textContent = srv.ping > 0 ? `${srv.ping} ms` : '— ms';
    el.curServerIp.textContent = `${srv.ip}:${srv.port}`;

    el.curServerDot.classList.toggle('is-offline', !srv.queried);
    el.miniDot.classList.toggle('is-off', !srv.queried);
    el.miniStatusText.textContent = srv.queried
      ? `${srv.name}: ${srv.online}/${srv.maxOnline}${srv.ping > 0 ? ' · ' + srv.ping + ' ms' : ''}`
      : `${srv.name}: ожидание ответа сервера`;

    updateProfileEmptyCard();
  }

  function renderServersModal() {
    const isFav = state.serverTab === 'favorites';
    el.addFavForm.classList.toggle('hidden', !isFav);
    const list = isFav ? state.favoriteServers : state.officialServers;

    el.serversGrid.innerHTML = '';
    if (!list.length) {
      const note = document.createElement('div');
      note.className = 'empty-note';
      note.textContent = isFav
        ? 'Избранных серверов пока нет. Добавьте IP:PORT ниже.'
        : 'Список серверов пока пуст.';
      el.serversGrid.appendChild(note);
      return;
    }

    list.forEach((srv, idx) => {
      const tile = document.createElement('div');
      tile.className = 'srv-tile' + (srvKey(srv) === state.selectedKey ? ' is-selected' : '');

      const banner = document.createElement('div');
      banner.className = 'srv-tile__banner';
      const badges = document.createElement('div');
      badges.className = 'srv-tile__badges';

      const tagLeft = document.createElement('span');
      tagLeft.className = 'srv-tag';
      tagLeft.textContent = isFav ? `ИЗБР. #${idx + 1}` : `#${srv.id || idx + 1} · ${srv.queried ? 'ОНЛАЙН' : 'ОФЛАЙН'}`;
      badges.appendChild(tagLeft);

      if (srv.badge) {
        const tagBonus = document.createElement('span');
        tagBonus.className = 'srv-tag srv-tag--bonus';
        tagBonus.textContent = srv.badge;
        badges.appendChild(tagBonus);
      }
      banner.appendChild(badges);

      const body = document.createElement('div');
      body.className = 'srv-tile__body';

      const titleRow = document.createElement('div');
      titleRow.className = 'srv-tile__title-row';
      const nameEl = document.createElement('span');
      nameEl.className = 'srv-tile__name';
      nameEl.textContent = srv.name || `${srv.ip}:${srv.port}`;
      const pingEl = document.createElement('span');
      pingEl.className = 'srv-tile__ping';
      pingEl.textContent = srv.ping > 0 ? `${srv.ping} ms` : '— ms';
      titleRow.append(nameEl, pingEl);

      const maxP = Math.max(1, Number(srv.maxOnline) || 1000);
      const pct = Math.min(100, Math.round(((Number(srv.online) || 0) / maxP) * 100));
      const bar = document.createElement('div');
      bar.className = 'srv-load-bar';
      const fill = document.createElement('span');
      fill.style.width = `${pct}%`;
      bar.appendChild(fill);

      const footer = document.createElement('div');
      footer.className = 'srv-tile__footer';
      const countEl = document.createElement('span');
      countEl.textContent = `${srv.online || 0} / ${maxP}`;

      const rightBtns = document.createElement('div');
      rightBtns.style.display = 'flex';
      rightBtns.style.gap = '5px';

      const ipBtn = document.createElement('button');
      ipBtn.type = 'button';
      ipBtn.className = 'srv-ip-btn';
      ipBtn.textContent = `${srv.ip}:${srv.port}`;
      ipBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        copyText(`${srv.ip}:${srv.port}`, 'IP скопирован');
      });
      rightBtns.appendChild(ipBtn);

      if (isFav) {
        const delBtn = document.createElement('button');
        delBtn.type = 'button';
        delBtn.className = 'srv-del-btn';
        delBtn.textContent = '×';
        delBtn.addEventListener('click', (e) => {
          e.stopPropagation();
          bridgeCall('removeFavoriteServer', srv.ip, srv.port);
        });
        rightBtns.appendChild(delBtn);
      }

      footer.append(countEl, rightBtns);
      body.append(titleRow, bar, footer);
      tile.append(banner, body);

      tile.addEventListener('click', () => {
        state.selectedKey = srvKey(srv);
        bridgeCall('selectServer', srv.ip, Number(srv.port), String(srv.name || ''));
        renderCurrentServer();
        closeModal('serversModal');
        toast(`Выбран сервер «${srv.name}»`);
      });

      el.serversGrid.appendChild(tile);
    });
  }

  function renderStats() {
    const s = state.stats || {};
    if (s.connected) {
      el.statsConnectedCard.classList.remove('hidden');
      el.statsEmptyCard.classList.add('hidden');
      el.statLevel.textContent = String(s.level ?? 1);
      const exp = Math.max(0, Number(s.exp) || 0);
      const expMax = Math.max(1, Number(s.expMax) || 1);
      el.statXpFill.style.width = `${Math.min(100, Math.round((exp / expMax) * 100))}%`;
      el.statXpText.textContent = `EXP ${exp} / ${expMax}`;
      el.statFamily.textContent = s.family || 'Нет';
      el.statCash.textContent = formatMoney(s.cash || 0);
    } else {
      el.statsConnectedCard.classList.add('hidden');
      el.statsEmptyCard.classList.remove('hidden');
      el.statsStateText.textContent = s.statusText || 'Не подключена';
      updateProfileEmptyCard();
    }
  }

  function renderStories() {
    el.storiesGrid.innerHTML = '';
    el.storiesDot.classList.toggle('is-off', !state.stories.length);
    if (!state.stories.length) {
      const note = document.createElement('div');
      note.className = 'empty-note';
      note.textContent = 'Новостей пока нет.';
      el.storiesGrid.appendChild(note);
      return;
    }

    state.stories.forEach((st) => {
      const card = document.createElement('div');
      card.className = 'story-card';

      if (st.image && /^https?:\/\//i.test(st.image)) {
        const img = document.createElement('img');
        img.className = 'story-card__img';
        img.src = st.image;
        img.alt = '';
        img.loading = 'lazy';
        img.onerror = () => img.remove();
        card.appendChild(img);
      }

      const scrim = document.createElement('div');
      scrim.className = 'story-card__scrim';
      card.appendChild(scrim);

      const content = document.createElement('div');
      content.className = 'story-card__content';
      if (st.badge) {
        const b = document.createElement('span');
        b.className = 'story-card__badge';
        b.textContent = st.badge;
        content.appendChild(b);
      }
      const title = document.createElement('div');
      title.className = 'story-card__title';
      title.textContent = st.title || '';
      content.appendChild(title);

      if (st.subtitle) {
        const sub = document.createElement('div');
        sub.className = 'story-card__sub';
        sub.textContent = st.subtitle;
        content.appendChild(sub);
      }

      if (st.actionUrl && /^https?:\/\//i.test(st.actionUrl)) {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'story-card__btn';
        btn.textContent = st.actionLabel || 'Открыть';
        btn.addEventListener('click', () => bridgeCall('openUrl', st.actionUrl));
        content.appendChild(btn);
      }

      card.appendChild(content);
      el.storiesGrid.appendChild(card);
    });
  }

  function renderSettings() {
    const s = state.settings;
    document.querySelectorAll('#gfxPresetGroup .opt-chip').forEach((b) => {
      b.classList.toggle('is-active', Number(b.dataset.preset) === Number(s.preset));
    });
    document.querySelectorAll('#atmoGroup .opt-chip').forEach((b) => {
      b.classList.toggle('is-active', Number(b.dataset.atmo) === Number(s.atmosphere));
    });
    document.querySelectorAll('#fpsLimitGroup .opt-chip').forEach((b) => {
      b.classList.toggle('is-active', Number(b.dataset.fps) === Number(s.fpsLimit));
    });
    document.querySelectorAll('#chatLinesGroup .opt-chip').forEach((b) => {
      b.classList.toggle('is-active', Number(b.dataset.chat) === Number(s.chatLines));
    });
    el.setDrawDist.value = String(s.drawDistance);
    el.valDrawDist.textContent = `${s.drawDistance}%`;
    el.setAndroidKb.checked = Boolean(s.androidKeyboard);
    el.setAutoAim.checked = Boolean(s.autoAim);
    el.setFpsCounter.checked = Boolean(s.fpsCounter);
    const cacheStr = state.hasCache ? 'Кэш установлен' : 'Кэш не найден';
    el.settingsMetaLine.textContent = `${state.version} · ${cacheStr} · SAMP/settings.ini`;
  }

  function renderCacheChip() {
    el.btnCacheChip.classList.toggle('is-missing', !state.hasCache);
    if (state.hasCache) {
      el.cacheChipText.textContent = 'Кэш готов';
    } else {
      el.cacheChipText.textContent = state.cacheSizeMb > 0 ? `Скачать кэш (${state.cacheSizeMb} МБ)` : 'Нужен кэш';
    }
  }

  /* ---------- МОДАЛЬНЫЕ ОКНА ---------- */
  function openModal(id) {
    const m = $(id);
    if (!m) return;
    if (id === 'serversModal') renderServersModal();
    if (id === 'storiesModal') renderStories();
    if (id === 'settingsModal') renderSettings();
    m.classList.add('is-open');
    m.setAttribute('aria-hidden', 'false');
  }

  function closeModal(id) {
    const m = $(id);
    if (!m) return;
    m.classList.remove('is-open');
    m.setAttribute('aria-hidden', 'true');
  }

  function closeTopModal() {
    const open = document.querySelectorAll('.modal-backdrop.is-open');
    if (open.length > 0) {
      closeModal(open[open.length - 1].id);
      return true;
    }
    return false;
  }

  document.querySelectorAll('[data-close-modal]').forEach((btn) => {
    btn.addEventListener('click', () => closeModal(btn.dataset.closeModal));
  });
  document.querySelectorAll('.modal-backdrop').forEach((bg) => {
    bg.addEventListener('click', (e) => {
      if (e.target === bg) closeModal(bg.id);
    });
  });

  /* ---------- ЗАПУСК ИГРЫ ---------- */
  function triggerPlay() {
    const res = updateNickUI(true);
    if (!res.valid) {
      el.nickInputWrap.classList.remove('is-shake');
      void el.nickInputWrap.offsetWidth;
      el.nickInputWrap.classList.add('is-shake');
      el.nickInput.focus();
      toast(res.msg, 'error');
      return;
    }
    const srv = getSelectedServer();
    if (!srv) {
      toast('Сервер не выбран', 'error');
      return;
    }
    bridgeCall('saveNickname', state.nickname);
    el.btnPlay.classList.add('is-busy');
    el.btnPlayLabel.textContent = 'ЗАПУСК...';
    setTimeout(() => {
      el.btnPlay.classList.remove('is-busy');
      el.btnPlayLabel.textContent = 'ИГРАТЬ';
    }, 1800);
    bridgeCall('play', state.nickname, srv.ip, Number(srv.port));
  }

  /* ---------- ПРИВЯЗКА СОБЫТИЙ ---------- */
  el.nickInput.addEventListener('input', () => updateNickUI(true));
  el.nickInput.addEventListener('blur', () => {
    updateNickUI(true);
    bridgeCall('requestPlayerStats', state.nickname);
  });
  el.nickInput.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') {
      el.nickInput.blur();
      triggerPlay();
    }
  });
  el.btnAutoFixNick.addEventListener('click', () => {
    if (!nickSuggestion) return;
    el.nickInput.value = nickSuggestion;
    updateNickUI(true);
    bridgeCall('requestPlayerStats', nickSuggestion);
    toast(`Ник исправлен: ${nickSuggestion}`);
  });
  el.btnClearNick.addEventListener('click', () => {
    el.nickInput.value = '';
    updateNickUI(false);
    el.nickInput.focus();
  });

  el.serverCard.addEventListener('click', () => openModal('serversModal'));
  el.btnOpenServers.addEventListener('click', (e) => {
    e.stopPropagation();
    openModal('serversModal');
  });
  el.btnPlay.addEventListener('click', triggerPlay);

  el.btnVersionCheck.addEventListener('click', () => bridgeCall('checkUpdate'));
  el.btnCacheChip.addEventListener('click', () => {
    if (!state.hasCache) bridgeCall('openCacheInstaller');
    else openModal('settingsModal');
  });
  el.btnCopyUid.addEventListener('click', () => copyText(state.uid, 'UID скопирован'));
  el.btnTg.addEventListener('click', () => bridgeCall('openUrl', state.telegramUrl));

  el.btnStories.addEventListener('click', () => openModal('storiesModal'));
  el.btnSupport.addEventListener('click', () => openModal('supportModal'));
  el.btnSettings.addEventListener('click', () => openModal('settingsModal'));
  el.btnExit.addEventListener('click', () => openModal('exitModal'));
  el.btnStatsInfo.addEventListener('click', () => openModal('statsInfoModal'));

  el.btnSupportCopyUid.addEventListener('click', () => copyText(state.uid, 'UID скопирован'));
  el.btnSupportTg.addEventListener('click', () => bridgeCall('openUrl', state.telegramUrl));
  el.btnRefreshStats.addEventListener('click', () => {
    bridgeCall('requestPlayerStats', state.nickname);
    toast('Запрос статистики отправлен');
  });
  el.btnConfirmExit.addEventListener('click', () => {
    closeModal('exitModal');
    bridgeCall('exitApp');
  });

  el.btnRefreshServers.addEventListener('click', () => {
    bridgeCall('refreshServers');
    toast('Обновление списка серверов...');
  });

  document.querySelectorAll('#serverTabs .filter-chip').forEach((chip) => {
    chip.addEventListener('click', () => {
      state.serverTab = chip.dataset.srvTab;
      document.querySelectorAll('#serverTabs .filter-chip').forEach((c) => c.classList.toggle('is-active', c === chip));
      renderServersModal();
    });
  });

  el.addFavForm.addEventListener('submit', (e) => {
    e.preventDefault();
    const raw = el.favIpInput.value.trim();
    if (!raw) return;
    const parts = raw.split(':');
    const host = parts[0].trim();
    const port = parts.length > 1 ? parseInt(parts[1].trim(), 10) : 7777;
    if (!host || !port || port < 1 || port > 65535) {
      toast('Введите адрес в формате IP:PORT', 'error');
      return;
    }
    bridgeCall('addFavoriteServer', host, port);
    el.favIpInput.value = '';
  });

  // Настройки -> немедленная запись в SAMP/settings.ini
  document.querySelectorAll('#gfxPresetGroup .opt-chip').forEach((btn) => {
    btn.addEventListener('click', () => {
      const p = Number(btn.dataset.preset);
      state.settings.preset = p;
      const presetDd = p === 0 ? 45 : p === 1 ? 65 : p === 3 ? 100 : 85;
      const presetAtmo = p === 0 ? 0 : p === 3 ? 1 : 2;
      state.settings.drawDistance = presetDd;
      state.settings.atmosphere = presetAtmo;
      renderSettings();
      bridgeCall('applyGraphicsPreset', p);
    });
  });

  document.querySelectorAll('#atmoGroup .opt-chip').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.settings.atmosphere = Number(btn.dataset.atmo);
      renderSettings();
      bridgeCall('setSettingInt', 'atmosphere', state.settings.atmosphere);
    });
  });

  el.setDrawDist.addEventListener('input', (e) => {
    const val = Number(e.target.value);
    state.settings.drawDistance = val;
    el.valDrawDist.textContent = `${val}%`;
    bridgeCall('setSettingInt', 'draw_distance', val);
  });

  document.querySelectorAll('#fpsLimitGroup .opt-chip').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.settings.fpsLimit = Number(btn.dataset.fps);
      renderSettings();
      bridgeCall('setSettingInt', 'fps_limit', state.settings.fpsLimit);
    });
  });

  document.querySelectorAll('#chatLinesGroup .opt-chip').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.settings.chatLines = Number(btn.dataset.chat);
      renderSettings();
      bridgeCall('setSettingInt', 'chat_lines', state.settings.chatLines);
    });
  });

  el.setAndroidKb.addEventListener('change', (e) => {
    state.settings.androidKeyboard = e.target.checked;
    bridgeCall('setSettingBool', 'android_keyboard', e.target.checked);
  });
  el.setAutoAim.addEventListener('change', (e) => {
    state.settings.autoAim = e.target.checked;
    bridgeCall('setSettingBool', 'auto_aim', e.target.checked);
  });
  el.setFpsCounter.addEventListener('change', (e) => {
    state.settings.fpsCounter = e.target.checked;
    bridgeCall('setSettingBool', 'fps_counter', e.target.checked);
  });

  el.btnCheckUpdate.addEventListener('click', () => bridgeCall('checkUpdate'));
  el.btnReinstallCache.addEventListener('click', () => bridgeCall('openCacheInstaller'));

  /* ---------- API ДЛЯ ANDROID (MainActivity.java) ---------- */
  global.GCLobby = {
    applyState(payload) {
      if (!payload || typeof payload !== 'object') return;
      if (typeof payload.nickname === 'string') {
        state.nickname = payload.nickname;
        if (document.activeElement !== el.nickInput) {
          el.nickInput.value = payload.nickname;
        }
      }
      if (typeof payload.uid === 'string' && payload.uid) {
        state.uid = payload.uid;
        el.uidValue.textContent = payload.uid;
      }
      if (typeof payload.version === 'string' && payload.version) {
        state.version = payload.version;
        el.btnVersionCheck.textContent = payload.version;
      }
      if (typeof payload.hasCache === 'boolean') state.hasCache = payload.hasCache;
      if (typeof payload.cacheSizeMb === 'number') state.cacheSizeMb = payload.cacheSizeMb;
      if (typeof payload.telegramUrl === 'string' && payload.telegramUrl) {
        state.telegramUrl = payload.telegramUrl;
      }
      if (typeof payload.selectedKey === 'string' && payload.selectedKey) {
        state.selectedKey = payload.selectedKey;
      }
      if (Array.isArray(payload.servers)) state.officialServers = payload.servers;
      if (Array.isArray(payload.favorites)) state.favoriteServers = payload.favorites;
      if (Array.isArray(payload.stories)) state.stories = payload.stories;
      if (payload.settings && typeof payload.settings === 'object') {
        state.settings = { ...state.settings, ...payload.settings };
      }
      if (payload.stats && typeof payload.stats === 'object') {
        state.stats = payload.stats;
      }
      updateNickUI(false);
      renderCurrentServer();
      renderCacheChip();
      renderStats();
      renderSettings();
      if ($('serversModal').classList.contains('is-open')) renderServersModal();
      if ($('storiesModal').classList.contains('is-open')) renderStories();
    },

    setServers(official, favorites) {
      if (Array.isArray(official)) state.officialServers = official;
      if (Array.isArray(favorites)) state.favoriteServers = favorites;
      renderCurrentServer();
      if ($('serversModal').classList.contains('is-open')) renderServersModal();
    },

    setStories(list) {
      if (Array.isArray(list)) state.stories = list;
      el.storiesDot.classList.toggle('is-off', !state.stories.length);
      if ($('storiesModal').classList.contains('is-open')) renderStories();
    },

    setPlayerStats(stats) {
      state.stats = stats && typeof stats === 'object' ? stats : { connected: false };
      renderStats();
    },

    showToast(msg, type) {
      toast(msg, type || 'ok');
    },

    handleBack() {
      if (closeTopModal()) return 'handled';
      openModal('exitModal');
      return 'handled';
    }
  };

  // Первичный рендер
  updateNickUI(false);
  renderCurrentServer();
  renderCacheChip();
  renderStats();
  renderStories();
  bridgeCall('onLobbyReady');
})(window);
