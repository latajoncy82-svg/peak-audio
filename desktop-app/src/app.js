(() => {
  const api = window.peakDesktop;
  const audio = new Audio();

  const DEMO_STATE = {
    tracks: [
      {
        id: 'demo_1',
        platform: 'tiktok',
        title: 'Alpine Midnight Drift (Synced from Phone)',
        author: 'DJ Peak Studio',
        format: 'mp3',
        duration_ms: 28000,
        file_size_bytes: 682000,
        waveform: Array.from({ length: 64 }, (_, i) => 0.25 + 0.65 * Math.abs(Math.sin(i * 0.25))),
      },
      {
        id: 'demo_2',
        platform: 'instagram',
        title: 'Snow Ridge Edit — Slowed Reverb',
        author: 'peak_edits',
        format: 'm4a',
        duration_ms: 34000,
        file_size_bytes: 912000,
        waveform: Array.from({ length: 64 }, (_, i) => 0.2 + 0.7 * Math.abs(Math.cos(i * 0.19))),
      },
      {
        id: 'demo_3',
        platform: 'youtube',
        title: 'Obsidian Horizon Shorts Loop',
        author: 'Peak Sound',
        format: 'm4a',
        duration_ms: 41000,
        file_size_bytes: 1120000,
        waveform: Array.from({ length: 64 }, (_, i) => 0.28 + 0.6 * Math.abs(Math.sin(i * 0.31))),
      },
    ],
    playlists: [
      {
        id: 'pl_demo',
        name: 'Nocne Edity z Telefonu',
        accent_hex: '#38BDF8',
        track_ids: ['demo_1', 'demo_2'],
      },
    ],
    settings: { default_repeat_mode: 'ONE', playback_speed: 1.0, auto_sync: true, volume: 0.9 },
  };

  let state = DEMO_STATE;
  let cloud = { signedIn: false, email: null, syncing: false, stage: null, lastSummary: null, info: null, error: null, useOtp: false };
  let activeTab = 'library';
  let platformFilter = '';
  let searchQuery = '';
  let selectedPlaylistId = null;

  let queueIds = [];
  let queueIdx = -1;
  let isPlaying = false;
  let repeatMode = 'ONE'; // ONE | ALL | OFF
  let shuffle = false;
  let speed = 1.0;

  let selectedSwatch = '#38BDF8';
  let pendingPickTrackId = null;
  let pendingRenameTrackId = null;
  let authEmailDraft = '';
  let authPassDraft = '';
  let authOtpDraft = '';

  const $ = (id) => document.getElementById(id);

  function showToast(msg) {
    const t = $('toast');
    t.textContent = msg;
    t.classList.remove('hidden');
    clearTimeout(showToast._timer);
    showToast._timer = setTimeout(() => t.classList.add('hidden'), 3200);
  }

  function formatDuration(ms) {
    if (!ms || ms <= 0) return '0:00';
    const sec = Math.floor(ms / 1000);
    return `${Math.floor(sec / 60)}:${String(sec % 60).padStart(2, '0')}`;
  }

  function formatBytes(bytes) {
    if (!bytes) return '0 KB';
    const kb = bytes / 1024;
    return kb < 1024 ? `${Math.round(kb)} KB` : `${(kb / 1024).toFixed(1)} MB`;
  }

  // Fallback light dismiss when <dialog closedby="any"> is unsupported
  if (!('closedBy' in HTMLDialogElement.prototype)) {
    const outside = (e, dlg) => {
      const r = dlg.getBoundingClientRect();
      return e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom;
    };
    for (const dlg of document.querySelectorAll('dialog[closedby="any"]')) {
      let pressedOutside = false;
      dlg.addEventListener('pointerdown', (e) => {
        pressedOutside = outside(e, dlg);
      });
      dlg.addEventListener('pointerup', (e) => {
        if (pressedOutside && outside(e, dlg)) dlg.close();
      });
    }
  }

  function getFilteredTracks() {
    return state.tracks.filter((t) => {
      if (platformFilter && t.platform !== platformFilter) return false;
      if (searchQuery) {
        const q = searchQuery.toLowerCase();
        const hit =
          (t.title || '').toLowerCase().includes(q) ||
          (t.author || '').toLowerCase().includes(q);
        if (!hit) return false;
      }
      return true;
    });
  }

  function currentTrack() {
    const id = queueIds[queueIdx];
    return state.tracks.find((t) => t.id === id) || null;
  }

  function renderTopCloud() {
    const btn = $('top-cloud-btn');
    const lbl = $('top-cloud-label');
    if (cloud.signedIn) {
      btn.classList.add('connected');
      lbl.textContent = cloud.syncing ? 'Synchronizuję…' : cloud.email || 'Chmura aktywna';
    } else {
      btn.classList.remove('connected');
      lbl.textContent = 'Zaloguj Gmailem';
    }
  }

  function renderSidebar() {
    const list = $('sidebar-playlists');
    list.innerHTML = '';
    for (const pl of state.playlists) {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'sidebar-pl-btn';
      btn.innerHTML = `<span class="pl-dot" style="background:${pl.accent_hex || '#38BDF8'}"></span><span class="pl-name"></span><span>${(pl.track_ids || []).length}</span>`;
      btn.querySelector('.pl-name').textContent = pl.name;
      btn.addEventListener('click', () => {
        selectedPlaylistId = pl.id;
        switchTab('playlists');
      });
      list.appendChild(btn);
    }
    const totalBytes = state.tracks.reduce((acc, t) => acc + (t.file_size_bytes || 0), 0);
    $('sidebar-stats').textContent = `${state.tracks.length} utworów · ${formatBytes(totalBytes)}`;
  }

  function renderDownloadPlaylistSelect() {
    const sel = $('dl-playlist-select');
    const prev = sel.value;
    sel.innerHTML = '<option value="">Tylko Biblioteka</option>';
    for (const pl of state.playlists) {
      const opt = document.createElement('option');
      opt.value = pl.id;
      opt.textContent = pl.name;
      sel.appendChild(opt);
    }
    sel.value = prev;
  }

  function renderTracks() {
    const container = $('tracks-list');
    const items = getFilteredTracks();
    const cur = currentTrack();

    if (items.length === 0) {
      container.innerHTML =
        '<div class="glass-card"><p class="subtitle">Brak utworów w tym widoku. Pobierz z TikToka/IG/YT Shorts, zaimportuj plik lub zaloguj się Gmailem w zakładce Konto i chmura, aby zsynchronizować telefon.</p></div>';
      return;
    }

    container.innerHTML = '';
    for (const tr of items) {
      const active = cur?.id === tr.id;
      const row = document.createElement('div');
      row.className = `track-row ${active ? 'playing' : ''}`;

      const thumb = document.createElement('div');
      thumb.className = 'track-thumb';
      if (tr.cover_url) {
        const img = document.createElement('img');
        img.src = tr.cover_url;
        img.alt = '';
        thumb.appendChild(img);
      } else {
        thumb.textContent = active && isPlaying ? '❚❚' : '♫';
      }

      const info = document.createElement('div');
      info.className = 'track-info';
      const titleDiv = document.createElement('div');
      titleDiv.className = 'track-title';
      titleDiv.textContent = tr.title;
      const subDiv = document.createElement('div');
      subDiv.className = 'track-sub';
      const badge = document.createElement('span');
      badge.className = `pill ${tr.platform}`;
      badge.textContent = tr.platform === 'youtube' ? 'YT' : tr.platform === 'instagram' ? 'IG' : tr.platform === 'local' ? 'PLIK' : 'TT';
      const metaText = document.createElement('span');
      metaText.textContent = `${tr.author || 'Autor'} · ${String(tr.format || 'mp3').toUpperCase()} · ${formatDuration(tr.duration_ms)} · ${formatBytes(tr.file_size_bytes)}`;
      subDiv.append(badge, metaText);
      info.append(titleDiv, subDiv);

      const actions = document.createElement('div');
      actions.className = 'track-actions';

      const playBtn = document.createElement('button');
      playBtn.type = 'button';
      playBtn.className = 'row-btn';
      playBtn.textContent = active && isPlaying ? 'Pauza' : '⟲ W kółko';
      playBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        if (active) togglePlay();
        else playTrack(tr.id, items.map((x) => x.id));
      });

      const addPlBtn = document.createElement('button');
      addPlBtn.type = 'button';
      addPlBtn.className = 'row-btn';
      addPlBtn.textContent = '+ Lista';
      addPlBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        openPickPlaylistDialog(tr.id);
      });

      const renBtn = document.createElement('button');
      renBtn.type = 'button';
      renBtn.className = 'row-btn';
      renBtn.textContent = '✎';
      renBtn.title = 'Zmień tytuł';
      renBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        openRenameDialog(tr);
      });

      const delBtn = document.createElement('button');
      delBtn.type = 'button';
      delBtn.className = 'row-btn danger';
      delBtn.textContent = '✕';
      delBtn.title = 'Usuń';
      delBtn.addEventListener('click', async (e) => {
        e.stopPropagation();
        if (!api) return;
        state = await api.deleteTrack(tr.id);
        showToast(`Usunięto: ${tr.title}`);
        renderAll();
      });

      actions.append(playBtn, addPlBtn, renBtn, delBtn);
      row.append(thumb, info, actions);
      row.addEventListener('click', () => {
        if (active) togglePlay();
        else playTrack(tr.id, items.map((x) => x.id));
      });
      container.appendChild(row);
    }
  }

  function renderPlaylists() {
    const grid = $('playlists-grid');
    const detail = $('playlist-detail');
    const backBtn = $('pl-back-btn');

    if (selectedPlaylistId) {
      const pl = state.playlists.find((p) => p.id === selectedPlaylistId);
      if (!pl) {
        selectedPlaylistId = null;
      } else {
        grid.classList.add('hidden');
        detail.classList.remove('hidden');
        backBtn.classList.remove('hidden');
        $('pl-heading').textContent = pl.name;
        const trackMap = new Map(state.tracks.map((t) => [t.id, t]));
        const plTracks = (pl.track_ids || []).map((id) => trackMap.get(id)).filter(Boolean);
        $('pl-subheading').textContent = `${plTracks.length} utworów na playliście`;

        detail.innerHTML = '';
        const topActions = document.createElement('div');
        topActions.className = 'header-btns';
        topActions.style.marginBottom = '14px';
        const playAll = document.createElement('button');
        playAll.type = 'button';
        playAll.className = 'btn-primary';
        playAll.textContent = '▶ Odtwarzaj listę w pętli';
        playAll.disabled = plTracks.length === 0;
        playAll.addEventListener('click', () => {
          repeatMode = 'ALL';
          updateRepeatButton();
          playTrack(plTracks[0].id, plTracks.map((x) => x.id));
        });
        const delPl = document.createElement('button');
        delPl.type = 'button';
        delPl.className = 'btn-outline';
        delPl.textContent = 'Usuń playlistę';
        delPl.addEventListener('click', async () => {
          if (!api) return;
          state = await api.deletePlaylist(pl.id);
          selectedPlaylistId = null;
          renderAll();
        });
        topActions.append(playAll, delPl);
        detail.appendChild(topActions);

        const listDiv = document.createElement('div');
        listDiv.className = 'tracks-list';
        for (let idx = 0; idx < plTracks.length; idx++) {
          const tr = plTracks[idx];
          const row = document.createElement('div');
          row.className = 'track-row';
          row.innerHTML = `<div class="track-thumb">${idx + 1}</div><div class="track-info"><div class="track-title"></div><div class="track-sub"></div></div><div class="track-actions"></div>`;
          row.querySelector('.track-title').textContent = tr.title;
          row.querySelector('.track-sub').textContent = `${tr.author || ''} · ${formatDuration(tr.duration_ms)}`;
          const acts = row.querySelector('.track-actions');
          const rmBtn = document.createElement('button');
          rmBtn.type = 'button';
          rmBtn.className = 'row-btn danger';
          rmBtn.textContent = 'Usuń z listy';
          rmBtn.addEventListener('click', async (e) => {
            e.stopPropagation();
            if (!api) return;
            state = await api.removeTrackFromPlaylist(pl.id, tr.id);
            renderAll();
          });
          acts.appendChild(rmBtn);
          row.addEventListener('click', () => playTrack(tr.id, plTracks.map((x) => x.id)));
          listDiv.appendChild(row);
        }
        detail.appendChild(listDiv);
        return;
      }
    }

    grid.classList.remove('hidden');
    detail.classList.add('hidden');
    backBtn.classList.add('hidden');
    $('pl-heading').textContent = 'Playlisty Offline';
    $('pl-subheading').textContent = 'Twórz kolekcje i odtwarzaj całą listę w pętli — zsynchronizowane z telefonem.';

    grid.innerHTML = '';
    for (const pl of state.playlists) {
      const card = document.createElement('div');
      card.className = 'pl-card';
      const accent = pl.accent_hex || '#38BDF8';
      card.innerHTML = `<div class="pl-card-art" style="background:${accent}26;border:1px solid ${accent}66;color:${accent}">♫</div><div class="pl-card-title"></div><div class="pl-card-meta">${(pl.track_ids || []).length} utworów</div>`;
      card.querySelector('.pl-card-title').textContent = pl.name;
      card.addEventListener('click', () => {
        selectedPlaylistId = pl.id;
        renderPlaylists();
      });
      grid.appendChild(card);
    }
  }

  function renderCloudPanel() {
    const panel = $('cloud-panel');
    if (cloud.signedIn) {
      panel.innerHTML = `
        <div class="info-banner">Połączono z chmurą Supabase jako <strong>${cloud.email}</strong></div>
        <p class="subtitle">${cloud.stage || cloud.lastSummary || 'Kliknij Synchronizuj teraz, aby pobrać na komputer utwory dodane na telefonie (oraz wysłać te pobrane na PC).'}</p>
        <div class="cloud-row">
          <button id="cloud-sync-btn" class="btn-primary" type="button" ${cloud.syncing ? 'disabled' : ''}>${cloud.syncing ? 'Synchronizuję…' : 'Synchronizuj teraz (Telefon ↔ PC)'}</button>
          <button id="cloud-logout-btn" class="btn-outline" type="button">Wyloguj</button>
        </div>
      `;
      $('cloud-sync-btn').addEventListener('click', runSync);
      $('cloud-logout-btn').addEventListener('click', async () => {
        if (!api) return;
        await api.signOut();
        cloud = { ...cloud, signedIn: false, email: null, lastSummary: null };
        renderAll();
      });
      return;
    }

    const emailElBefore = $('auth-email');
    if (emailElBefore) authEmailDraft = emailElBefore.value;
    const passElBefore = $('auth-pass');
    if (passElBefore) authPassDraft = passElBefore.value;
    const otpElBefore = $('auth-otp');
    if (otpElBefore) authOtpDraft = otpElBefore.value;

    panel.innerHTML = `
      <p class="subtitle">Wpisz ten sam adres Gmail co w aplikacji na telefonie — automatycznie zsynchronizuje wszystkie pobrane utwory, okładki i playlisty.</p>
      <div class="filter-bar">
        <button id="auth-mode-pass" class="chip ${!cloud.useOtp ? 'active' : ''}" type="button">Email (Gmail) + Hasło</button>
        <button id="auth-mode-otp" class="chip ${cloud.useOtp ? 'active' : ''}" type="button">Jednorazowy kod na Gmail</button>
      </div>
      <div>
        <label class="field-label" for="auth-email">Adres Gmail (taki sam jak w aplikacji na telefonie)</label>
        <input id="auth-email" type="email" placeholder="twoj.nick@gmail.com" />
      </div>
      ${
        !cloud.useOtp
          ? `
        <div>
          <label class="field-label" for="auth-pass">Hasło (min. 6 znaków)</label>
          <input id="auth-pass" type="password" placeholder="••••••••" />
        </div>
        <div class="cloud-row">
          <button id="auth-login-btn" class="btn-primary" type="button">Zaloguj się</button>
          <button id="auth-signup-btn" class="btn-outline" type="button">Załóż nowe konto</button>
        </div>
      `
          : `
        <div>
          <label class="field-label" for="auth-otp">Kod z Gmaila</label>
          <input id="auth-otp" type="text" placeholder="Wpisz kod otrzymany na maila" />
        </div>
        <div class="cloud-row">
          <button id="auth-send-otp-btn" class="btn-outline" type="button">Wyślij kod na Gmail</button>
          <button id="auth-verify-otp-btn" class="btn-primary" type="button">Potwierdź kod</button>
        </div>
      `
      }
      ${cloud.info ? `<div class="info-banner">${cloud.info}</div>` : ''}
      ${cloud.error ? `<div class="error-box">${cloud.error}</div>` : ''}
    `;

    const emailInput = $('auth-email');
    emailInput.value = authEmailDraft;
    emailInput.addEventListener('input', (e) => { authEmailDraft = e.target.value; });

    $('auth-mode-pass').addEventListener('click', () => {
      cloud.useOtp = false;
      renderCloudPanel();
    });
    $('auth-mode-otp').addEventListener('click', () => {
      cloud.useOtp = true;
      renderCloudPanel();
    });

    if (!cloud.useOtp) {
      const passInput = $('auth-pass');
      passInput.value = authPassDraft;
      passInput.addEventListener('input', (e) => { authPassDraft = e.target.value; });

      $('auth-login-btn').addEventListener('click', async () => {
        if (!api) return;
        try {
          cloud.error = null;
          const res = await api.signIn(emailInput.value, passInput.value);
          cloud.signedIn = true;
          cloud.email = res.email;
          cloud.info = 'Zalogowano pomyślnie!';
          renderAll();
          runSync();
        } catch (e) {
          cloud.error = e.message;
          renderCloudPanel();
        }
      });
      $('auth-signup-btn').addEventListener('click', async () => {
        if (!api) return;
        try {
          cloud.error = null;
          const res = await api.signUp(emailInput.value, passInput.value);
          if (res.signedIn) {
            cloud.signedIn = true;
            cloud.email = res.email;
            renderAll();
            runSync();
          } else {
            cloud.info = `Wysłano link potwierdzający na ${res.email} (sprawdź też folder Spam). Po kliknięciu zaloguj się.`;
            renderCloudPanel();
          }
        } catch (e) {
          cloud.error = e.message;
          renderCloudPanel();
        }
      });
    } else {
      const otpInput = $('auth-otp');
      otpInput.value = authOtpDraft;
      otpInput.addEventListener('input', (e) => { authOtpDraft = e.target.value; });

      $('auth-send-otp-btn').addEventListener('click', async () => {
        if (!api) return;
        try {
          cloud.error = null;
          await api.sendOtp(emailInput.value);
          cloud.info = 'Wysłano kod na Twój Gmail!';
          renderCloudPanel();
        } catch (e) {
          cloud.error = e.message;
          renderCloudPanel();
        }
      });
      $('auth-verify-otp-btn').addEventListener('click', async () => {
        if (!api) return;
        try {
          cloud.error = null;
          const res = await api.verifyOtp(emailInput.value, otpInput.value);
          cloud.signedIn = true;
          cloud.email = res.email;
          renderAll();
          runSync();
        } catch (e) {
          cloud.error = e.message;
          renderCloudPanel();
        }
      });
    }
  }

  function drawWaveform() {
    const canvas = $('waveform-canvas');
    const ctx = canvas.getContext('2d');
    const tr = currentTrack();
    const peaks = tr?.waveform?.length ? tr.waveform : Array(64).fill(0.3);
    const total = audio.duration && isFinite(audio.duration) ? audio.duration : (tr?.duration_ms || 1) / 1000;
    const progress = total > 0 ? Math.min(1, Math.max(0, audio.currentTime / total)) : 0;

    ctx.clearRect(0, 0, canvas.width, canvas.height);
    const gap = 3;
    const bw = (canvas.width - gap * (peaks.length - 1)) / peaks.length;
    const mid = canvas.height / 2;

    peaks.forEach((amp, i) => {
      const h = Math.max(4, amp * canvas.height * 0.85);
      const x = i * (bw + gap);
      const active = i / peaks.length <= progress;
      ctx.fillStyle = active ? '#38BDF8' : '#223254';
      ctx.beginPath();
      ctx.roundRect(x, mid - h / 2, bw, h, 2);
      ctx.fill();
    });
  }

  function renderPlayerBar() {
    const tr = currentTrack();
    $('player-title').textContent = tr ? tr.title : 'Wybierz utwór z biblioteki';
    $('player-author').textContent = tr ? `${tr.author || 'Autor'} · ${tr.platform.toUpperCase()}` : 'Peak Audio Desktop';
    $('btn-play').textContent = isPlaying ? '❚❚' : '▶';
    const cov = $('player-cover');
    if (tr?.cover_url) {
      cov.innerHTML = '';
      const img = document.createElement('img');
      img.src = tr.cover_url;
      cov.appendChild(img);
    } else {
      cov.textContent = '♫';
    }
    drawWaveform();
  }

  function playTrack(trackId, queueList) {
    queueIds = queueList?.length ? queueList : state.tracks.map((t) => t.id);
    queueIdx = queueIds.indexOf(trackId);
    if (queueIdx < 0) queueIdx = 0;
    const tr = currentTrack();
    if (!tr) return;
    if (tr.audio_url) {
      audio.src = tr.audio_url;
      audio.playbackRate = speed;
      audio.play().catch(() => {});
      isPlaying = true;
    } else {
      showToast(`Tryb podglądu: ${tr.title}`);
      isPlaying = false;
    }
    if ('mediaSession' in navigator) {
      navigator.mediaSession.metadata = new MediaMetadata({ title: tr.title, artist: tr.author || 'Peak Audio' });
    }
    renderPlayerBar();
    renderTracks();
  }

  function togglePlay() {
    if (!currentTrack()) {
      const first = getFilteredTracks()[0];
      if (first) playTrack(first.id);
      return;
    }
    if (!audio.src) return;
    if (audio.paused) {
      audio.play().catch(() => {});
      isPlaying = true;
    } else {
      audio.pause();
      isPlaying = false;
    }
    renderPlayerBar();
    renderTracks();
  }

  function nextTrack() {
    if (!queueIds.length) return;
    if (shuffle) {
      queueIdx = Math.floor(Math.random() * queueIds.length);
    } else {
      queueIdx = (queueIdx + 1) % queueIds.length;
    }
    playTrack(queueIds[queueIdx], queueIds);
  }

  function prevTrack() {
    if (!queueIds.length) return;
    queueIdx = (queueIdx - 1 + queueIds.length) % queueIds.length;
    playTrack(queueIds[queueIdx], queueIds);
  }

  function updateRepeatButton() {
    const btn = $('btn-repeat');
    if (repeatMode === 'ONE') {
      btn.textContent = '⟲ 1';
      btn.classList.add('active');
    } else if (repeatMode === 'ALL') {
      btn.textContent = '⟲ Lista';
      btn.classList.add('active');
    } else {
      btn.textContent = '⟲ Wył.';
      btn.classList.remove('active');
    }
  }

  function switchTab(tab) {
    activeTab = tab;
    document.querySelectorAll('.nav-item').forEach((b) => b.classList.toggle('active', b.dataset.tab === tab));
    document.querySelectorAll('.tab-view').forEach((v) => v.classList.toggle('active', v.id === `view-${tab}`));
    renderAll();
  }

  function openPickPlaylistDialog(trackId) {
    pendingPickTrackId = trackId;
    const list = $('pick-pl-list');
    list.innerHTML = '';
    if (!state.playlists.length) {
      list.innerHTML = '<p class="subtitle">Nie masz jeszcze playlist. Utwórz pierwszą w zakładce Playlisty.</p>';
    } else {
      for (const pl of state.playlists) {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'btn-outline';
        btn.textContent = `${pl.name} (${(pl.track_ids || []).length})`;
        btn.addEventListener('click', async () => {
          if (api && pendingPickTrackId) {
            state = await api.addTrackToPlaylist(pl.id, pendingPickTrackId);
            showToast(`Dodano do: ${pl.name}`);
            renderAll();
          }
          $('pick-playlist-dialog').close();
        });
        list.appendChild(btn);
      }
    }
    $('pick-playlist-dialog').showModal();
  }

  function openRenameDialog(track) {
    pendingRenameTrackId = track.id;
    $('rename-input').value = track.title;
    $('rename-dialog').showModal();
  }

  async function runSync() {
    if (!api) {
      switchTab('cloud');
      return;
    }
    if (!cloud.signedIn) {
      switchTab('cloud');
      return;
    }
    if (cloud.syncing) return;
    cloud.syncing = true;
    cloud.error = null;
    renderTopCloud();
    if (activeTab === 'cloud') renderCloudPanel();
    try {
      const res = await api.syncCloud();
      state = res.state;
      cloud.lastSummary = `Zsynchronizowano: ↑${res.summary.uploaded} wysłanych · ↓${res.summary.downloaded} pobranych z telefonu`;
      showToast(cloud.lastSummary);
    } catch (e) {
      cloud.error = e.message;
      showToast(`Błąd synchronizacji: ${e.message}`);
    } finally {
      cloud.syncing = false;
      cloud.stage = null;
      renderAll();
    }
  }

  function renderAll() {
    renderTopCloud();
    renderSidebar();
    renderDownloadPlaylistSelect();
    renderTracks();
    renderPlaylists();
    const panel = $('cloud-panel');
    if (activeTab === 'cloud' && (!panel || !panel.contains(document.activeElement))) {
      renderCloudPanel();
    }
    renderPlayerBar();
  }

  // Event bindings
  $('win-min').addEventListener('click', () => api?.minimizeWindow());
  $('win-max').addEventListener('click', () => api?.maximizeWindow());
  $('win-close').addEventListener('click', () => api?.closeWindow());
  $('top-cloud-btn').addEventListener('click', () => (cloud.signedIn ? runSync() : switchTab('cloud')));
  $('sync-now-btn').addEventListener('click', runSync);

  document.querySelectorAll('.nav-item').forEach((b) =>
    b.addEventListener('click', () => {
      if (b.dataset.tab !== 'playlists') selectedPlaylistId = null;
      switchTab(b.dataset.tab);
    }),
  );

  $('search-input').addEventListener('input', (e) => {
    searchQuery = e.target.value;
    renderTracks();
  });

  document.querySelectorAll('#platform-filters .chip').forEach((c) =>
    c.addEventListener('click', () => {
      platformFilter = c.dataset.platform || '';
      document.querySelectorAll('#platform-filters .chip').forEach((x) => x.classList.toggle('active', x === c));
      renderTracks();
    }),
  );

  $('import-local-btn').addEventListener('click', async () => {
    if (!api) return;
    const next = await api.importLocalFiles();
    if (next) {
      state = next;
      showToast('Zaimportowano pliki lokalne.');
      renderAll();
      if (cloud.signedIn) runSync();
    }
  });

  $('dl-paste-btn').addEventListener('click', async () => {
    const txt = api ? await api.readClipboard() : await navigator.clipboard?.readText?.().catch(() => '');
    if (txt) $('dl-url-input').value = txt;
  });

  $('dl-start-btn').addEventListener('click', async () => {
    if (!api) return;
    const rawInput = $('dl-url-input').value.trim();
    if (!rawInput) return;
    $('dl-error-box').classList.add('hidden');
    $('dl-progress-box').classList.remove('hidden');
    $('dl-start-btn').disabled = true;
    try {
      const res = await api.downloadMedia({
        rawInput,
        customTitle: $('dl-title-input').value.trim(),
        targetPlaylistId: $('dl-playlist-select').value || null,
      });
      state = res.state;
      $('dl-url-input').value = '';
      $('dl-title-input').value = '';
      showToast(`Pobrano: ${res.track.title}`);
      renderAll();
      if (cloud.signedIn) runSync();
    } catch (e) {
      $('dl-error-box').textContent = e.message;
      $('dl-error-box').classList.remove('hidden');
    } finally {
      $('dl-start-btn').disabled = false;
      $('dl-progress-box').classList.add('hidden');
    }
  });

  $('sidebar-new-pl').addEventListener('click', () => $('playlist-dialog').showModal());
  $('pl-create-btn').addEventListener('click', () => $('playlist-dialog').showModal());
  $('pl-back-btn').addEventListener('click', () => {
    selectedPlaylistId = null;
    renderPlaylists();
  });

  document.querySelectorAll('.color-swatch').forEach((sw) =>
    sw.addEventListener('click', () => {
      selectedSwatch = sw.dataset.hex;
      document.querySelectorAll('.color-swatch').forEach((x) => x.classList.toggle('active', x === sw));
    }),
  );

  $('playlist-dialog').addEventListener('close', async () => {
    const dlg = $('playlist-dialog');
    const rv = dlg.returnValue;
    dlg.returnValue = '';
    if (rv === 'confirm' && api) {
      const name = $('pl-name-input').value.trim();
      if (name) {
        state = await api.createPlaylist(name, selectedSwatch);
        $('pl-name-input').value = '';
        renderAll();
        if (cloud.signedIn) runSync();
      }
    }
  });

  $('rename-dialog').addEventListener('close', async () => {
    const dlg = $('rename-dialog');
    const rv = dlg.returnValue;
    dlg.returnValue = '';
    if (rv === 'confirm' && api && pendingRenameTrackId) {
      const next = $('rename-input').value.trim();
      if (next) {
        state = await api.renameTrack(pendingRenameTrackId, next);
        renderAll();
      }
    }
  });

  $('btn-play').addEventListener('click', togglePlay);
  $('btn-next').addEventListener('click', nextTrack);
  $('btn-prev').addEventListener('click', prevTrack);
  $('btn-shuffle').addEventListener('click', () => {
    shuffle = !shuffle;
    $('btn-shuffle').classList.toggle('active', shuffle);
  });
  $('btn-repeat').addEventListener('click', () => {
    repeatMode = repeatMode === 'ONE' ? 'ALL' : repeatMode === 'ALL' ? 'OFF' : 'ONE';
    updateRepeatButton();
  });

  const speeds = [0.8, 1.0, 1.15, 1.25];
  $('btn-speed').addEventListener('click', () => {
    const idx = speeds.findIndex((s) => Math.abs(s - speed) < 0.05);
    speed = speeds[(idx + 1) % speeds.length];
    audio.playbackRate = speed;
    $('btn-speed').textContent = `${speed}x`;
  });

  $('volume-slider').addEventListener('input', (e) => {
    audio.volume = Number(e.target.value);
  });

  $('waveform-canvas').addEventListener('click', (e) => {
    const r = e.currentTarget.getBoundingClientRect();
    const frac = Math.min(1, Math.max(0, (e.clientX - r.left) / r.width));
    if (audio.duration && isFinite(audio.duration)) {
      audio.currentTime = frac * audio.duration;
      drawWaveform();
    }
  });

  audio.addEventListener('timeupdate', () => {
    $('time-current').textContent = formatDuration(audio.currentTime * 1000);
    $('time-total').textContent = formatDuration((audio.duration || 0) * 1000);
    drawWaveform();
  });

  audio.addEventListener('ended', () => {
    if (repeatMode === 'ONE') {
      audio.currentTime = 0;
      audio.play().catch(() => {});
    } else if (repeatMode === 'ALL' || queueIdx < queueIds.length - 1) {
      nextTrack();
    } else {
      isPlaying = false;
      renderPlayerBar();
    }
  });

  audio.addEventListener('error', () => {
    isPlaying = false;
    renderPlayerBar();
    renderTracks();
    showToast('Nie udało się odtworzyć tego pliku audio.');
  });

  document.addEventListener('keydown', (e) => {
    const tag = document.activeElement?.tagName;
    if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return;
    if (e.code === 'Space') {
      e.preventDefault();
      togglePlay();
    }
  });

  $('check-update-btn').addEventListener('click', async () => {
    if (!api) return;
    const upd = await api.checkUpdate();
    if (upd?.hasNewer) {
      showToast(`Dostępna nowa wersja ${upd.tag}!`);
      api.openExternal(upd.url);
    } else {
      showToast('Masz najnowszą wersję Peak Audio.');
    }
  });

  if (api) {
    api.onDownloadProgress((p) => {
      $('dl-stage-label').textContent = p.stageLabel;
      const pct = Math.round((p.fraction || 0) * 100);
      $('dl-progress-pct').textContent = `${pct}%`;
      $('dl-progress-fill').style.width = `${pct}%`;
    });
    api.onCloudSyncStage((stage) => {
      cloud.stage = stage;
      if (activeTab === 'cloud') renderCloudPanel();
    });
  }

  async function init() {
    if (api) {
      const info = await api.getAppInfo();
      $('app-ver-badge').textContent = `v${info.version}`;
      state = await api.loadState();
      const sess = await api.getCloudSession();
      cloud.signedIn = Boolean(sess?.signedIn);
      cloud.email = sess?.email || null;
      if (cloud.signedIn) {
        runSync();
      }
    }
    updateRepeatButton();
    renderAll();
  }

  init();
})();
