const state = {
  catalog: null,
  singleFile: null,
  singleMeta: null,
  selectedTarget: null,
  batchFiles: [],
  history: [],
};

const $ = (id) => document.getElementById(id);

function formatBytes(bytes) {
  if (!Number.isFinite(bytes)) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB'];
  let i = 0;
  let val = bytes;
  while (val >= 1024 && i < units.length - 1) {
    val /= 1024;
    i++;
  }
  return `${val.toFixed(i === 0 ? 0 : 2)} ${units[i]}`;
}

async function init() {
  bindTabs();
  bindDropzones();
  bindPresets();

  try {
    const [healthRes, catRes] = await Promise.all([fetch('/api/health'), fetch('/api/catalog')]);
    if (healthRes.ok) {
      const pill = $('serverStatus');
      pill.classList.add('online');
      pill.querySelector('span:last-child').textContent = 'Engine Ready (FFmpeg + Studio)';
    }
    if (catRes.ok) {
      state.catalog = await catRes.json();
      renderMatrix();
    }
  } catch {
    $('serverStatus').querySelector('span:last-child').textContent = 'Engine Offline';
  }
}

function bindTabs() {
  document.querySelectorAll('.tab-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      document.querySelectorAll('.tab-btn').forEach((b) => b.classList.remove('active'));
      document.querySelectorAll('.tab-panel').forEach((p) => p.classList.remove('active'));
      btn.classList.add('active');
      $(`tab-${btn.dataset.tab}`).classList.add('active');
    });
  });
}

function bindDropzones() {
  const sDrop = $('singleDropzone');
  const sInput = $('singleFileInput');

  $('browseSingleBtn').addEventListener('click', (e) => {
    e.stopPropagation();
    sInput.click();
  });
  sDrop.addEventListener('click', () => sInput.click());
  sInput.addEventListener('change', () => {
    if (sInput.files[0]) handleSingleFile(sInput.files[0]);
  });

  ['dragenter', 'dragover'].forEach((ev) => {
    sDrop.addEventListener(ev, (e) => { e.preventDefault(); sDrop.classList.add('dragover'); });
  });
  ['dragleave', 'drop'].forEach((ev) => {
    sDrop.addEventListener(ev, (e) => { e.preventDefault(); sDrop.classList.remove('dragover'); });
  });
  sDrop.addEventListener('drop', (e) => {
    if (e.dataTransfer.files[0]) handleSingleFile(e.dataTransfer.files[0]);
  });

  $('clearSingleBtn').addEventListener('click', resetSingle);
  $('targetSearch').addEventListener('input', renderTargets);
  $('resetOptionsBtn').addEventListener('click', renderOptions);
  $('convertBtn').addEventListener('click', runSingleConvert);
  $('clearHistoryBtn').addEventListener('click', () => {
    state.history = [];
    renderHistory();
  });

  // Batch
  const bDrop = $('batchDropzone');
  const bInput = $('batchFileInput');
  $('browseBatchBtn').addEventListener('click', (e) => { e.stopPropagation(); bInput.click(); });
  bDrop.addEventListener('click', () => bInput.click());
  bInput.addEventListener('change', () => addBatchFiles(Array.from(bInput.files)));
  ['dragenter', 'dragover'].forEach((ev) => {
    bDrop.addEventListener(ev, (e) => { e.preventDefault(); bDrop.classList.add('dragover'); });
  });
  ['dragleave', 'drop'].forEach((ev) => {
    bDrop.addEventListener(ev, (e) => { e.preventDefault(); bDrop.classList.remove('dragover'); });
  });
  bDrop.addEventListener('drop', (e) => addBatchFiles(Array.from(e.dataTransfer.files)));

  $('batchMode').addEventListener('change', () => {
    $('batchTargetField').style.display = $('batchMode').value === 'merge_pdf' ? 'none' : 'flex';
  });
  $('clearBatchBtn').addEventListener('click', () => {
    state.batchFiles = [];
    $('batchControls').classList.add('hidden');
    $('batchResult').classList.add('hidden');
  });
  $('runBatchBtn').addEventListener('click', runBatch);
}

function bindPresets() {
  document.querySelectorAll('.preset-chip').forEach((chip) => {
    chip.addEventListener('click', () => {
      const p = chip.dataset.preset;
      if (p === 'mkv2mp4') selectTargetIfAvailable('mp4');
      if (p === 'extract_mp3') selectTargetIfAvailable('mp3');
      if (p === 'mp3_wav') {
        const tgt = state.singleMeta?.extension === 'wav' ? 'mp3' : 'wav';
        selectTargetIfAvailable(tgt);
      }
      if (p === 'img_compress') {
        selectTargetIfAvailable('webp');
        setTimeout(() => {
          const q = $('opt_quality');
          if (q) q.value = 78;
          const w = $('opt_width');
          if (w && !w.value) w.value = 1280;
        }, 30);
      }
      if (p === 'img2pdf') selectTargetIfAvailable('pdf');
      if (p === 'pdf2png') selectTargetIfAvailable('png');
    });
  });
}

function selectTargetIfAvailable(ext) {
  if (!state.singleMeta) {
    $('singleFileInput').click();
    return;
  }
  const targets = state.singleMeta.compatible_targets || [];
  if (targets.includes(ext)) {
    state.selectedTarget = ext;
    renderTargets();
    renderOptions();
    $('convertBtn').disabled = false;
  }
}

function resetSingle() {
  state.singleFile = null;
  state.singleMeta = null;
  state.selectedTarget = null;
  $('singleFileInput').value = '';
  $('singleFileMeta').classList.add('hidden');
  $('sourcePreviewBox').classList.add('hidden');
  $('singleResult').classList.add('hidden');
  $('singleError').classList.add('hidden');
  $('targetGrid').innerHTML = '<div class="empty-hint">Upload a file on the left to unlock all compatible target extensions.</div>';
  $('optionsContainer').innerHTML = '<div class="empty-hint">Editing &amp; compression controls appear automatically for your file type.</div>';
  $('convertBtn').disabled = true;
}

async function handleSingleFile(file) {
  state.singleFile = file;
  $('singleError').classList.add('hidden');
  $('singleResult').classList.add('hidden');

  const fd = new FormData();
  fd.append('file', file);

  try {
    const res = await fetch('/api/inspect', { method: 'POST', body: fd });
    const meta = await res.json();
    if (!res.ok) throw new Error(meta.detail || 'Inspect failed');
    state.singleMeta = meta;

    $('singleFileMeta').classList.remove('hidden');
    $('metaCategoryBadge').textContent = (meta.category || 'file').toUpperCase();
    $('metaFilename').textContent = meta.filename;

    const chips = [
      `Size: ${formatBytes(meta.size_bytes)}`,
      `Ext: .${meta.extension}`,
    ];
    const d = meta.details || {};
    if (d.width && d.height) chips.push(`${d.width} × ${d.height} px`);
    if (d.duration_label) chips.push(`Duration: ${d.duration_label}`);
    if (d.video_codec) chips.push(`Video: ${d.video_codec}`);
    if (d.audio_codec) chips.push(`Audio: ${d.audio_codec}`);
    if (d.sample_rate) chips.push(`${d.sample_rate} Hz`);
    if (d.pages) chips.push(`${d.pages} pages`);
    if (d.file_count !== undefined) chips.push(`${d.file_count} items`);
    if (d.lines) chips.push(`${d.lines} lines`);

    $('metaChips').innerHTML = chips.map((c) => `<span class="meta-chip">${c}</span>`).join('');
    renderSourcePreview(file, meta);

    // Pick sensible default target
    const targets = meta.compatible_targets || [];
    const defaultPick = targets.find((t) => t !== meta.extension) || targets[0] || null;
    state.selectedTarget = defaultPick;
    renderTargets();
    renderOptions();
    $('convertBtn').disabled = !state.selectedTarget;
  } catch (err) {
    $('singleError').textContent = err.message;
    $('singleError').classList.remove('hidden');
  }
}

function renderSourcePreview(file, meta) {
  const box = $('sourcePreviewBox');
  const content = $('sourcePreviewContent');
  content.innerHTML = '';
  const url = URL.createObjectURL(file);

  if (meta.category === 'image' && meta.extension !== 'tiff' && meta.extension !== 'tga') {
    const img = document.createElement('img');
    img.src = url;
    img.id = 'liveSourceImg';
    content.appendChild(img);
    box.classList.remove('hidden');
  } else if (meta.category === 'video') {
    const v = document.createElement('video');
    v.src = url;
    v.controls = true;
    content.appendChild(v);
    box.classList.remove('hidden');
  } else if (meta.category === 'audio') {
    const a = document.createElement('audio');
    a.src = url;
    a.controls = true;
    content.appendChild(a);
    box.classList.remove('hidden');
  } else if (['json', 'yaml', 'yml', 'csv', 'tsv', 'xml', 'toml', 'md', 'txt', 'html', 'ini'].includes(meta.extension)) {
    const reader = new FileReader();
    reader.onload = () => {
      const pre = document.createElement('pre');
      pre.textContent = String(reader.result || '').slice(0, 1800);
      content.appendChild(pre);
      box.classList.remove('hidden');
    };
    reader.readAsText(file.slice(0, 8192));
  } else {
    box.classList.add('hidden');
  }
}

function renderTargets() {
  const grid = $('targetGrid');
  if (!state.singleMeta) return;
  const filter = $('targetSearch').value.trim().toLowerCase();
  const targets = (state.singleMeta.compatible_targets || []).filter((ext) => ext.includes(filter));

  if (!targets.length) {
    grid.innerHTML = '<div class="empty-hint">No matching formats.</div>';
    return;
  }

  grid.innerHTML = '';
  targets.forEach((ext) => {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = `ext-btn ${state.selectedTarget === ext ? 'selected' : ''}`;
    btn.textContent = ext.toUpperCase();
    btn.addEventListener('click', () => {
      state.selectedTarget = ext;
      renderTargets();
      renderOptions();
      $('convertBtn').disabled = false;
    });
    grid.appendChild(btn);
  });
}

function renderOptions() {
  const container = $('optionsContainer');
  if (!state.singleMeta || !state.selectedTarget) return;

  const srcCat = state.singleMeta.category;
  const tgt = state.selectedTarget;
  const audioSet = new Set(['mp3', 'wav', 'flac', 'aac', 'm4a', 'ogg', 'opus', 'wma', 'aiff', 'ac3']);
  const imageSet = new Set(['png', 'jpg', 'jpeg', 'webp', 'bmp', 'gif', 'tiff', 'ico', 'tga', 'ppm', 'avif', 'pdf']);

  // Video -> Audio extraction or Audio -> Audio
  if ((srcCat === 'audio' || srcCat === 'video') && audioSet.has(tgt)) {
    container.innerHTML = `
      <div class="field"><label>Audio Bitrate</label>
        <select id="opt_audio_bitrate">
          <option value="320k">320 kbps (Max)</option>
          <option value="256k">256 kbps</option>
          <option value="192k" selected>192 kbps (Balanced)</option>
          <option value="128k">128 kbps</option>
          <option value="96k">96 kbps (Compact)</option>
          <option value="64k">64 kbps (Voice)</option>
        </select>
      </div>
      <div class="field"><label>Sample Rate</label>
        <select id="opt_sample_rate">
          <option value="">Original</option>
          <option value="48000">48000 Hz</option>
          <option value="44100">44100 Hz (CD)</option>
          <option value="22050">22050 Hz</option>
          <option value="16000">16000 Hz</option>
        </select>
      </div>
      <div class="field"><label>Channels</label>
        <select id="opt_channels">
          <option value="">Original</option>
          <option value="2">Stereo (2 ch)</option>
          <option value="1">Mono (1 ch)</option>
        </select>
      </div>
      <div class="field"><label>Volume Gain (dB)</label>
        <input type="number" id="opt_volume_db" value="0" min="-20" max="20" step="1" />
      </div>
      <div class="field"><label>Trim Start (sec / HH:MM:SS)</label>
        <input type="text" id="opt_start_time" placeholder="e.g. 00:00:05" />
      </div>
      <div class="field"><label>Trim End (sec / HH:MM:SS)</label>
        <input type="text" id="opt_end_time" placeholder="e.g. 00:00:30" />
      </div>
      <div class="field"><label>Playback Speed</label>
        <select id="opt_speed">
          <option value="0.5">0.5×</option>
          <option value="0.75">0.75×</option>
          <option value="1.0" selected>1.0×</option>
          <option value="1.25">1.25×</option>
          <option value="1.5">1.5×</option>
          <option value="2.0">2.0×</option>
        </select>
      </div>
      <div class="toggle-row">
        <input type="checkbox" id="opt_normalize_audio" />
        <label for="opt_normalize_audio">Normalize Loudness</label>
      </div>
    `;
    return;
  }

  // Video -> Video / GIF
  if (srcCat === 'video' || (state.singleMeta.extension === 'gif' && ['mp4', 'webm', 'mkv'].includes(tgt))) {
    container.innerHTML = `
      <div class="field"><label>Resolution Preset</label>
        <select id="opt_res_preset">
          <option value="">Original</option>
          <option value="1920x1080">1080p (Full HD)</option>
          <option value="1280x720">720p (HD)</option>
          <option value="854x480">480p (SD)</option>
          <option value="640x360">360p (Compact)</option>
        </select>
      </div>
      <div class="field"><label>Custom Width × Height</label>
        <div class="inline-inputs">
          <input type="number" id="opt_width" placeholder="Width" min="16" />
          <input type="number" id="opt_height" placeholder="Height" min="16" />
        </div>
      </div>
      <div class="field"><label>Compression Level</label>
        <select id="opt_video_quality">
          <option value="lossless">Near Lossless (CRF 16)</option>
          <option value="high">High Quality (CRF 20)</option>
          <option value="balanced" selected>Balanced (CRF 24)</option>
          <option value="compact">Compact (CRF 29)</option>
          <option value="tiny">Tiny / Max Compress (CRF 35)</option>
        </select>
      </div>
      <div class="field"><label>Frame Rate (FPS)</label>
        <select id="opt_fps">
          <option value="">Original</option>
          <option value="60">60 fps</option>
          <option value="30">30 fps</option>
          <option value="24">24 fps</option>
          <option value="15">15 fps</option>
          <option value="10">10 fps</option>
        </select>
      </div>
      <div class="field"><label>Rotate</label>
        <select id="opt_rotate">
          <option value="0">0°</option>
          <option value="90">90° CW</option>
          <option value="180">180°</option>
          <option value="270">270° CW</option>
        </select>
      </div>
      <div class="field"><label>Speed</label>
        <select id="opt_speed">
          <option value="0.5">0.5×</option>
          <option value="1.0" selected>1.0×</option>
          <option value="1.5">1.5×</option>
          <option value="2.0">2.0×</option>
        </select>
      </div>
      <div class="field"><label>Trim Start</label>
        <input type="text" id="opt_start_time" placeholder="00:00:00" />
      </div>
      <div class="field"><label>Trim End</label>
        <input type="text" id="opt_end_time" placeholder="00:00:15" />
      </div>
      <div class="toggle-row">
        <input type="checkbox" id="opt_remove_audio" />
        <label for="opt_remove_audio">Mute / Remove Audio</label>
      </div>
      <div class="toggle-row">
        <input type="checkbox" id="opt_flip_h" />
        <label for="opt_flip_h">Flip Horizontal</label>
      </div>
    `;
    $('opt_res_preset').addEventListener('change', (e) => {
      if (!e.target.value) return;
      const [w, h] = e.target.value.split('x');
      $('opt_width').value = w;
      $('opt_height').value = h;
    });
    return;
  }

  // Image -> Image / PDF
  if (srcCat === 'image' && imageSet.has(tgt)) {
    const d = state.singleMeta.details || {};
    container.innerHTML = `
      <div class="field"><label>Resize Width × Height (px)</label>
        <div class="inline-inputs">
          <input type="number" id="opt_width" placeholder="${d.width || 'Width'}" min="1" />
          <input type="number" id="opt_height" placeholder="${d.height || 'Height'}" min="1" />
        </div>
      </div>
      <div class="field"><label>Scale % (<span id="scalePctLabel">100</span>%)</label>
        <input type="range" id="opt_scale_percent" min="10" max="250" value="100" />
      </div>
      <div class="field"><label>Quality / Compress (<span id="qualityLabel">88</span>)</label>
        <input type="range" id="opt_quality" min="5" max="100" value="88" />
      </div>
      <div class="field"><label>Target Max Size (KB, optional)</label>
        <input type="number" id="opt_target_kb" placeholder="e.g. 200" min="10" />
      </div>
      <div class="field"><label>Rotate</label>
        <select id="opt_rotate">
          <option value="0">0°</option>
          <option value="90">90° CW</option>
          <option value="180">180°</option>
          <option value="270">270° CW</option>
        </select>
      </div>
      <div class="field"><label>Brightness (<span id="brightLabel">1.0</span>)</label>
        <input type="range" id="opt_brightness" min="0.3" max="2.0" step="0.05" value="1.0" />
      </div>
      <div class="field"><label>Contrast (<span id="contrastLabel">1.0</span>)</label>
        <input type="range" id="opt_contrast" min="0.3" max="2.0" step="0.05" value="1.0" />
      </div>
      <div class="field"><label>Blur Radius</label>
        <input type="number" id="opt_blur" value="0" min="0" max="20" step="0.5" />
      </div>
      <div class="toggle-row">
        <input type="checkbox" id="opt_keep_aspect" checked />
        <label for="opt_keep_aspect">Keep Aspect Ratio</label>
      </div>
      <div class="toggle-row">
        <input type="checkbox" id="opt_grayscale" />
        <label for="opt_grayscale">Grayscale</label>
      </div>
      <div class="toggle-row">
        <input type="checkbox" id="opt_sepia" />
        <label for="opt_sepia">Sepia</label>
      </div>
      <div class="toggle-row">
        <input type="checkbox" id="opt_sharpen" />
        <label for="opt_sharpen">Sharpen</label>
      </div>
      <div class="toggle-row">
        <input type="checkbox" id="opt_flip_h" />
        <label for="opt_flip_h">Flip H</label>
      </div>
      <div class="toggle-row">
        <input type="checkbox" id="opt_strip_exif" checked />
        <label for="opt_strip_exif">Strip EXIF Metadata</label>
      </div>
    `;

    // Live UI labels + CSS preview
    const bindRange = (id, labelId) => {
      $(id).addEventListener('input', () => {
        $(labelId).textContent = $(id).value;
        updateLiveImagePreview();
      });
    };
    bindRange('opt_scale_percent', 'scalePctLabel');
    bindRange('opt_quality', 'qualityLabel');
    bindRange('opt_brightness', 'brightLabel');
    bindRange('opt_contrast', 'contrastLabel');
    ['opt_rotate', 'opt_grayscale', 'opt_sepia', 'opt_flip_h', 'opt_blur'].forEach((id) => {
      $(id).addEventListener('input', updateLiveImagePreview);
    });
    return;
  }

  // PDF / Ebook
  if (['pdf', 'epub', 'xps', 'cbz'].includes(state.singleMeta.extension)) {
    container.innerHTML = `
      <div class="field"><label>Page Range (optional)</label>
        <input type="text" id="opt_page_range" placeholder="e.g. 1-3, 5" />
      </div>
      <div class="field"><label>Render DPI (for images)</label>
        <select id="opt_dpi">
          <option value="72">72 DPI (Compact)</option>
          <option value="150" selected>150 DPI (Standard)</option>
          <option value="300">300 DPI (Print HD)</option>
        </select>
      </div>
      <div class="field"><label>Image Quality</label>
        <input type="number" id="opt_quality" value="88" min="10" max="100" />
      </div>
    `;
    return;
  }

  container.innerHTML = '<div class="empty-hint">Ready for direct format conversion — no extra options required.</div>';
}

function updateLiveImagePreview() {
  const img = $('liveSourceImg');
  if (!img) return;
  const br = $('opt_brightness')?.value || 1;
  const ct = $('opt_contrast')?.value || 1;
  const gs = $('opt_grayscale')?.checked ? 1 : 0;
  const sp = $('opt_sepia')?.checked ? 1 : 0;
  const bl = $('opt_blur')?.value || 0;
  const rot = $('opt_rotate')?.value || 0;
  const flipH = $('opt_flip_h')?.checked ? -1 : 1;

  img.style.filter = `brightness(${br}) contrast(${ct}) grayscale(${gs}) sepia(${sp}) blur(${bl}px)`;
  img.style.transform = `rotate(${rot}deg) scaleX(${flipH})`;
}

function collectOptions() {
  const opts = {};
  document.querySelectorAll('#optionsContainer [id^="opt_"]').forEach((el) => {
    const key = el.id.replace('opt_', '');
    if (key === 'res_preset') return;
    if (el.type === 'checkbox') {
      opts[key] = el.checked;
    } else if (el.value !== '') {
      opts[key] = el.type === 'number' || el.type === 'range' ? Number(el.value) : el.value;
    }
  });
  return opts;
}

async function runSingleConvert() {
  if (!state.singleFile || !state.selectedTarget) return;
  $('singleError').classList.add('hidden');
  $('singleResult').classList.add('hidden');
  $('singleProgress').classList.remove('hidden');
  $('convertBtn').disabled = true;

  const fd = new FormData();
  fd.append('file', state.singleFile);
  fd.append('target_ext', state.selectedTarget);
  fd.append('options', JSON.stringify(collectOptions()));

  try {
    const res = await fetch('/api/convert', { method: 'POST', body: fd });
    const data = await res.json();
    if (!res.ok) throw new Error(data.detail || 'Conversion failed');

    $('singleResult').classList.remove('hidden');
    $('resultFilename').textContent = data.output_filename;
    $('resultDownloadBtn').href = data.download_url;
    $('resultDownloadBtn').download = data.output_filename;

    const delta = data.original_size > 0
      ? Math.round(((data.output_size - data.original_size) / data.original_size) * 100)
      : 0;
    const deltaText = delta <= 0 ? `${Math.abs(delta)}% smaller` : `+${delta}% larger`;
    $('sizeCompare').innerHTML = `${formatBytes(data.original_size)} → <strong>${formatBytes(data.output_size)}</strong> (${deltaText})`;

    renderResultPreview(data);

    state.history.unshift(data);
    renderHistory();
  } catch (err) {
    $('singleError').textContent = err.message;
    $('singleError').classList.remove('hidden');
  } finally {
    $('singleProgress').classList.add('hidden');
    $('convertBtn').disabled = false;
  }
}

function renderResultPreview(data) {
  const box = $('resultPreviewBox');
  const content = $('resultPreviewContent');
  content.innerHTML = '';

  const mime = data.mime || '';
  if (mime.startsWith('image/') && !['image/tiff', 'image/x-tga'].includes(mime)) {
    const img = document.createElement('img');
    img.src = data.preview_url;
    content.appendChild(img);
    box.classList.remove('hidden');
  } else if (mime.startsWith('video/')) {
    const v = document.createElement('video');
    v.src = data.preview_url;
    v.controls = true;
    content.appendChild(v);
    box.classList.remove('hidden');
  } else if (mime.startsWith('audio/')) {
    const a = document.createElement('audio');
    a.src = data.preview_url;
    a.controls = true;
    content.appendChild(a);
    box.classList.remove('hidden');
  } else if (mime.startsWith('text/') || mime === 'application/json' || mime === 'application/xml') {
    fetch(data.preview_url)
      .then((r) => r.text())
      .then((txt) => {
        const pre = document.createElement('pre');
        pre.textContent = txt.slice(0, 2000);
        content.appendChild(pre);
        box.classList.remove('hidden');
      });
  } else {
    box.classList.add('hidden');
  }
}

function renderHistory() {
  const card = $('historyCard');
  const list = $('historyList');
  if (!state.history.length) {
    card.classList.add('hidden');
    return;
  }
  card.classList.remove('hidden');
  list.innerHTML = state.history.slice(0, 12).map((item) => `
    <div class="history-item">
      <div>
        <div><strong>${item.output_filename}</strong></div>
        <div style="color:var(--muted);font-size:0.76rem">${formatBytes(item.original_size)} → ${formatBytes(item.output_size)}</div>
      </div>
      <a class="btn btn-secondary" href="${item.download_url}" download="${item.output_filename}">⬇</a>
    </div>
  `).join('');
}

function addBatchFiles(files) {
  state.batchFiles = state.batchFiles.concat(files);
  if (!state.batchFiles.length) return;
  $('batchControls').classList.remove('hidden');
  $('batchFileList').innerHTML = state.batchFiles.map((f, idx) => `
    <div class="batch-item">
      <span>${idx + 1}. ${f.name}</span>
      <span style="color:var(--muted)">${formatBytes(f.size)}</span>
    </div>
  `).join('');
}

async function runBatch() {
  if (!state.batchFiles.length) return;
  $('batchError').classList.add('hidden');
  $('batchResult').classList.add('hidden');
  $('runBatchBtn').disabled = true;
  $('runBatchBtn').textContent = 'Processing Batch…';

  const opts = {};
  const w = $('batchWidth').value;
  const q = $('batchQuality').value;
  if (w) opts.width = Number(w);
  if (q) opts.quality = Number(q);

  const fd = new FormData();
  state.batchFiles.forEach((f) => fd.append('files', f));
  fd.append('mode', $('batchMode').value);
  fd.append('target_ext', $('batchTargetExt').value);
  fd.append('options', JSON.stringify(opts));

  try {
    const res = await fetch('/api/batch', { method: 'POST', body: fd });
    const data = await res.json();
    if (!res.ok) throw new Error(data.detail || 'Batch job failed');

    $('batchResult').classList.remove('hidden');
    $('batchResult').innerHTML = `
      <div class="result-head">
        <div>
          <span class="badge badge-success">BATCH COMPLETE</span>
          <h3>${data.output_filename} (${formatBytes(data.output_size)})</h3>
        </div>
        <a class="btn btn-primary" href="${data.download_url}" download="${data.output_filename}">⬇ Download Output</a>
      </div>
    `;
  } catch (err) {
    $('batchError').textContent = err.message;
    $('batchError').classList.remove('hidden');
  } finally {
    $('runBatchBtn').disabled = false;
    $('runBatchBtn').textContent = 'Run Batch Job';
  }
}

function renderMatrix() {
  if (!state.catalog) return;
  const grouped = {};
  Object.values(state.catalog.formats).forEach((fmt) => {
    grouped[fmt.category] = grouped[fmt.category] || [];
    grouped[fmt.category].push(fmt);
  });

  $('matrixGrid').innerHTML = Object.entries(grouped).map(([cat, list]) => `
    <div class="matrix-card">
      <h3>${cat} (${list.length} formats)</h3>
      <div class="matrix-tags">
        ${list.map((f) => `<span class="matrix-tag" title="${f.description}">.${f.ext}</span>`).join('')}
      </div>
    </div>
  `).join('');
}

init();
