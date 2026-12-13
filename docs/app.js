/* OmniConvert Studio — 100% Client-Side Browser Engine (GitHub Pages Edition) */

const FORMAT_GROUPS = {
  video: ['mp4', 'mkv', 'webm', 'avi', 'mov', 'flv', 'm4v', 'ts', '3gp', 'gif'],
  audio: ['mp3', 'wav', 'flac', 'aac', 'm4a', 'ogg', 'opus', 'aiff'],
  image: ['png', 'jpg', 'jpeg', 'webp', 'bmp', 'gif', 'ico', 'svg'],
  document: ['pdf', 'md', 'html', 'htm', 'txt'],
  data: ['json', 'yaml', 'yml', 'csv', 'tsv', 'xml'],
  archive: ['zip'],
};

const MIME_MAP = {
  mp4: 'video/mp4', mkv: 'video/x-matroska', webm: 'video/webm', avi: 'video/x-msvideo',
  mov: 'video/quicktime', flv: 'video/x-flv', m4v: 'video/x-m4v', ts: 'video/mp2t',
  '3gp': 'video/3gpp', gif: 'image/gif',
  mp3: 'audio/mpeg', wav: 'audio/wav', flac: 'audio/flac', aac: 'audio/aac',
  m4a: 'audio/mp4', ogg: 'audio/ogg', opus: 'audio/opus', aiff: 'audio/aiff',
  png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', webp: 'image/webp',
  bmp: 'image/bmp', ico: 'image/x-icon', svg: 'image/svg+xml',
  pdf: 'application/pdf', md: 'text/markdown', html: 'text/html', txt: 'text/plain',
  json: 'application/json', yaml: 'application/x-yaml', csv: 'text/csv',
  tsv: 'text/tab-separated-values', xml: 'application/xml', zip: 'application/zip',
};

const state = {
  singleFile: null,
  singleMeta: null,
  selectedTarget: null,
  batchFiles: [],
  history: [],
  ffmpeg: null,
  ffmpegLoading: null,
};

const $ = (id) => document.getElementById(id);

function getExt(filename) {
  const clean = (filename || '').trim().toLowerCase();
  return clean.includes('.') ? clean.split('.').pop() : '';
}

function getStem(filename) {
  const idx = filename.lastIndexOf('.');
  return idx > 0 ? filename.slice(0, idx) : filename;
}

function getCategory(ext) {
  for (const [cat, list] of Object.entries(FORMAT_GROUPS)) {
    if (list.includes(ext)) return cat;
  }
  return 'unknown';
}

function getTargetsFor(ext) {
  const cat = getCategory(ext);
  if (cat === 'video') return [...FORMAT_GROUPS.video, ...FORMAT_GROUPS.audio, 'png', 'jpg', 'webp', 'zip'];
  if (cat === 'audio') return [...FORMAT_GROUPS.audio, 'mp4', 'zip'];
  if (cat === 'image') {
    const base = ['png', 'jpg', 'webp', 'bmp', 'ico', 'pdf', 'zip'];
    if (ext === 'gif') base.push('mp4', 'webm');
    return base;
  }
  if (ext === 'pdf') return ['png', 'jpg', 'webp', 'txt', 'zip'];
  if (cat === 'document') return ['pdf', 'html', 'md', 'txt', 'zip'];
  if (cat === 'data') return ['json', 'yaml', 'csv', 'tsv', 'xml', 'html', 'md', 'pdf', 'txt', 'zip'];
  if (cat === 'archive') return ['zip'];
  return ['zip', 'txt', 'pdf'];
}

function formatBytes(bytes) {
  if (!Number.isFinite(bytes)) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB'];
  let i = 0;
  let val = bytes;
  while (val >= 1024 && i < units.length - 1) { val /= 1024; i++; }
  return `${val.toFixed(i === 0 ? 0 : 2)} ${units[i]}`;
}

function setProgress(pct, label) {
  $('singleProgress').classList.remove('hidden');
  $('progressFill').style.width = `${Math.max(5, Math.min(100, pct))}%`;
  $('progressLabel').textContent = label;
}

function init() {
  if (window.pdfjsLib) {
    window.pdfjsLib.GlobalWorkerOptions.workerSrc =
      'https://cdnjs.cloudflare.com/ajax/libs/pdf.js/3.11.174/pdf.worker.min.js';
  }
  bindTabs();
  bindDropzones();
  bindPresets();
  renderMatrix();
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
  $('browseSingleBtn').addEventListener('click', (e) => { e.stopPropagation(); sInput.click(); });
  sDrop.addEventListener('click', () => sInput.click());
  sInput.addEventListener('change', () => { if (sInput.files[0]) handleSingleFile(sInput.files[0]); });

  ['dragenter', 'dragover'].forEach((ev) => sDrop.addEventListener(ev, (e) => { e.preventDefault(); sDrop.classList.add('dragover'); }));
  ['dragleave', 'drop'].forEach((ev) => sDrop.addEventListener(ev, (e) => { e.preventDefault(); sDrop.classList.remove('dragover'); }));
  sDrop.addEventListener('drop', (e) => { if (e.dataTransfer.files[0]) handleSingleFile(e.dataTransfer.files[0]); });

  $('clearSingleBtn').addEventListener('click', resetSingle);
  $('targetSearch').addEventListener('input', renderTargets);
  $('resetOptionsBtn').addEventListener('click', renderOptions);
  $('convertBtn').addEventListener('click', runSingleConvert);
  $('clearHistoryBtn').addEventListener('click', () => { state.history = []; renderHistory(); });

  const bDrop = $('batchDropzone');
  const bInput = $('batchFileInput');
  $('browseBatchBtn').addEventListener('click', (e) => { e.stopPropagation(); bInput.click(); });
  bDrop.addEventListener('click', () => bInput.click());
  bInput.addEventListener('change', () => addBatchFiles(Array.from(bInput.files)));
  ['dragenter', 'dragover'].forEach((ev) => bDrop.addEventListener(ev, (e) => { e.preventDefault(); bDrop.classList.add('dragover'); }));
  ['dragleave', 'drop'].forEach((ev) => bDrop.addEventListener(ev, (e) => { e.preventDefault(); bDrop.classList.remove('dragover'); }));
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
      if (p === 'mp3_wav') selectTargetIfAvailable(state.singleMeta?.extension === 'wav' ? 'mp3' : 'wav');
      if (p === 'img_compress') {
        selectTargetIfAvailable('webp');
        setTimeout(() => {
          if ($('opt_quality')) $('opt_quality').value = 78;
          if ($('opt_width') && !$('opt_width').value) $('opt_width').value = 1280;
        }, 30);
      }
      if (p === 'img2pdf') selectTargetIfAvailable('pdf');
      if (p === 'pdf2png') selectTargetIfAvailable('png');
    });
  });
}

function selectTargetIfAvailable(ext) {
  if (!state.singleMeta) { $('singleFileInput').click(); return; }
  if ((state.singleMeta.compatible_targets || []).includes(ext)) {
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
  $('targetGrid').innerHTML = '<div class="empty-hint">Upload a file on the left to unlock compatible target extensions.</div>';
  $('optionsContainer').innerHTML = '<div class="empty-hint">Editing &amp; compression controls appear automatically for your file type.</div>';
  $('convertBtn').disabled = true;
}

async function handleSingleFile(file) {
  state.singleFile = file;
  $('singleError').classList.add('hidden');
  $('singleResult').classList.add('hidden');

  const ext = getExt(file.name);
  const category = getCategory(ext);
  const targets = getTargetsFor(ext);
  const details = {};

  if (category === 'image') {
    try {
      const dims = await probeImageDimensions(file);
      details.width = dims.width;
      details.height = dims.height;
    } catch {}
  } else if (ext === 'pdf' && window.pdfjsLib) {
    try {
      const buf = await file.arrayBuffer();
      const pdf = await window.pdfjsLib.getDocument({ data: buf }).promise;
      details.pages = pdf.numPages;
    } catch {}
  }

  const meta = {
    filename: file.name,
    extension: ext || 'bin',
    category,
    size_bytes: file.size,
    details,
    compatible_targets: targets,
  };
  state.singleMeta = meta;

  $('singleFileMeta').classList.remove('hidden');
  $('metaCategoryBadge').textContent = category.toUpperCase();
  $('metaFilename').textContent = meta.filename;

  const chips = [`Size: ${formatBytes(meta.size_bytes)}`, `Ext: .${meta.extension}`];
  if (details.width && details.height) chips.push(`${details.width} × ${details.height} px`);
  if (details.pages) chips.push(`${details.pages} pages`);
  $('metaChips').innerHTML = chips.map((c) => `<span class="meta-chip">${c}</span>`).join('');

  renderSourcePreview(file, meta);

  state.selectedTarget = targets.find((t) => t !== meta.extension) || targets[0] || null;
  renderTargets();
  renderOptions();
  $('convertBtn').disabled = !state.selectedTarget;
}

function probeImageDimensions(file) {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file);
    const img = new Image();
    img.onload = () => { URL.revokeObjectURL(url); resolve({ width: img.naturalWidth, height: img.naturalHeight }); };
    img.onerror = (e) => { URL.revokeObjectURL(url); reject(e); };
    img.src = url;
  });
}

function renderSourcePreview(file, meta) {
  const box = $('sourcePreviewBox');
  const content = $('sourcePreviewContent');
  content.innerHTML = '';
  const url = URL.createObjectURL(file);

  if (meta.category === 'image') {
    const img = document.createElement('img');
    img.src = url;
    img.id = 'liveSourceImg';
    content.appendChild(img);
    box.classList.remove('hidden');
  } else if (meta.category === 'video') {
    const v = document.createElement('video');
    v.src = url; v.controls = true;
    content.appendChild(v);
    box.classList.remove('hidden');
  } else if (meta.category === 'audio') {
    const a = document.createElement('audio');
    a.src = url; a.controls = true;
    content.appendChild(a);
    box.classList.remove('hidden');
  } else if (['json', 'yaml', 'yml', 'csv', 'tsv', 'xml', 'md', 'txt', 'html'].includes(meta.extension)) {
    const r = new FileReader();
    r.onload = () => {
      const pre = document.createElement('pre');
      pre.textContent = String(r.result || '').slice(0, 1800);
      content.appendChild(pre);
      box.classList.remove('hidden');
    };
    r.readAsText(file.slice(0, 8192));
  } else {
    box.classList.add('hidden');
  }
}

function renderTargets() {
  const grid = $('targetGrid');
  if (!state.singleMeta) return;
  const filter = $('targetSearch').value.trim().toLowerCase();
  const targets = (state.singleMeta.compatible_targets || []).filter((ext) => ext.includes(filter));
  if (!targets.length) { grid.innerHTML = '<div class="empty-hint">No matching formats.</div>'; return; }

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
  const audioSet = new Set(FORMAT_GROUPS.audio);
  const imageSet = new Set(['png', 'jpg', 'jpeg', 'webp', 'bmp', 'ico', 'pdf']);

  if ((srcCat === 'audio' || srcCat === 'video') && audioSet.has(tgt)) {
    container.innerHTML = `
      <div class="field"><label>Audio Bitrate</label>
        <select id="opt_audio_bitrate">
          <option value="320k">320 kbps</option>
          <option value="256k">256 kbps</option>
          <option value="192k" selected>192 kbps</option>
          <option value="128k">128 kbps</option>
          <option value="96k">96 kbps</option>
        </select>
      </div>
      <div class="field"><label>Sample Rate</label>
        <select id="opt_sample_rate">
          <option value="">Original</option>
          <option value="48000">48000 Hz</option>
          <option value="44100">44100 Hz</option>
          <option value="22050">22050 Hz</option>
        </select>
      </div>
      <div class="field"><label>Channels</label>
        <select id="opt_channels">
          <option value="">Original</option>
          <option value="2">Stereo (2 ch)</option>
          <option value="1">Mono (1 ch)</option>
        </select>
      </div>
      <div class="field"><label>Trim Start</label><input type="text" id="opt_start_time" placeholder="00:00:00" /></div>
      <div class="field"><label>Trim End</label><input type="text" id="opt_end_time" placeholder="00:00:30" /></div>
      <div class="field"><label>Volume Gain (dB)</label><input type="number" id="opt_volume_db" value="0" min="-20" max="20" /></div>
    `;
    return;
  }

  if (srcCat === 'video' || (state.singleMeta.extension === 'gif' && ['mp4', 'webm'].includes(tgt))) {
    container.innerHTML = `
      <div class="field"><label>Resolution Preset</label>
        <select id="opt_res_preset">
          <option value="">Original</option>
          <option value="1920x1080">1080p</option>
          <option value="1280x720">720p</option>
          <option value="854x480">480p</option>
          <option value="640x360">360p</option>
        </select>
      </div>
      <div class="field"><label>Custom Width × Height</label>
        <div class="inline-inputs">
          <input type="number" id="opt_width" placeholder="Width" min="16" />
          <input type="number" id="opt_height" placeholder="Height" min="16" />
        </div>
      </div>
      <div class="field"><label>Compression Level</label>
        <select id="opt_crf">
          <option value="20">High Quality (CRF 20)</option>
          <option value="24" selected>Balanced (CRF 24)</option>
          <option value="29">Compact (CRF 29)</option>
          <option value="35">Tiny (CRF 35)</option>
        </select>
      </div>
      <div class="field"><label>FPS</label>
        <select id="opt_fps">
          <option value="">Original</option>
          <option value="60">60 fps</option>
          <option value="30">30 fps</option>
          <option value="24">24 fps</option>
          <option value="12">12 fps</option>
        </select>
      </div>
      <div class="field"><label>Trim Start</label><input type="text" id="opt_start_time" placeholder="00:00:00" /></div>
      <div class="field"><label>Trim End</label><input type="text" id="opt_end_time" placeholder="00:00:15" /></div>
      <div class="toggle-row"><input type="checkbox" id="opt_remove_audio" /><label for="opt_remove_audio">Mute Audio</label></div>
    `;
    $('opt_res_preset').addEventListener('change', (e) => {
      if (!e.target.value) return;
      const [w, h] = e.target.value.split('x');
      $('opt_width').value = w;
      $('opt_height').value = h;
    });
    return;
  }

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
      <div class="field"><label>Brightness (<span id="brightLabel">100</span>%)</label>
        <input type="range" id="opt_brightness" min="30" max="200" value="100" />
      </div>
      <div class="field"><label>Contrast (<span id="contrastLabel">100</span>%)</label>
        <input type="range" id="opt_contrast" min="30" max="200" value="100" />
      </div>
      <div class="field"><label>Blur (px)</label><input type="number" id="opt_blur" value="0" min="0" max="20" step="0.5" /></div>
      <div class="toggle-row"><input type="checkbox" id="opt_keep_aspect" checked /><label for="opt_keep_aspect">Keep Aspect Ratio</label></div>
      <div class="toggle-row"><input type="checkbox" id="opt_grayscale" /><label for="opt_grayscale">Grayscale</label></div>
      <div class="toggle-row"><input type="checkbox" id="opt_sepia" /><label for="opt_sepia">Sepia</label></div>
      <div class="toggle-row"><input type="checkbox" id="opt_invert" /><label for="opt_invert">Invert</label></div>
      <div class="toggle-row"><input type="checkbox" id="opt_flip_h" /><label for="opt_flip_h">Flip H</label></div>
    `;
    const bindRange = (id, labelId) => $(id).addEventListener('input', () => { $(labelId).textContent = $(id).value; updateLiveImagePreview(); });
    bindRange('opt_scale_percent', 'scalePctLabel');
    bindRange('opt_quality', 'qualityLabel');
    bindRange('opt_brightness', 'brightLabel');
    bindRange('opt_contrast', 'contrastLabel');
    ['opt_rotate', 'opt_grayscale', 'opt_sepia', 'opt_invert', 'opt_flip_h', 'opt_blur'].forEach((id) => $(id).addEventListener('input', updateLiveImagePreview));
    return;
  }

  if (state.singleMeta.extension === 'pdf') {
    container.innerHTML = `
      <div class="field"><label>Page Range (optional)</label><input type="text" id="opt_page_range" placeholder="e.g. 1-3, 5" /></div>
      <div class="field"><label>Render Scale</label>
        <select id="opt_pdf_scale">
          <option value="1">72 DPI (Compact)</option>
          <option value="2" selected>150 DPI (Standard)</option>
          <option value="3">220 DPI (HD)</option>
        </select>
      </div>
    `;
    return;
  }

  container.innerHTML = '<div class="empty-hint">Ready for direct client-side format conversion.</div>';
}

function updateLiveImagePreview() {
  const img = $('liveSourceImg');
  if (!img) return;
  const br = ($('opt_brightness')?.value || 100) / 100;
  const ct = ($('opt_contrast')?.value || 100) / 100;
  const gs = $('opt_grayscale')?.checked ? 1 : 0;
  const sp = $('opt_sepia')?.checked ? 1 : 0;
  const inv = $('opt_invert')?.checked ? 1 : 0;
  const bl = $('opt_blur')?.value || 0;
  const rot = $('opt_rotate')?.value || 0;
  const flipH = $('opt_flip_h')?.checked ? -1 : 1;
  img.style.filter = `brightness(${br}) contrast(${ct}) grayscale(${gs}) sepia(${sp}) invert(${inv}) blur(${bl}px)`;
  img.style.transform = `rotate(${rot}deg) scaleX(${flipH})`;
}

function collectOptions() {
  const opts = {};
  document.querySelectorAll('#optionsContainer [id^="opt_"]').forEach((el) => {
    const key = el.id.replace('opt_', '');
    if (key === 'res_preset') return;
    if (el.type === 'checkbox') opts[key] = el.checked;
    else if (el.value !== '') opts[key] = el.type === 'number' || el.type === 'range' ? Number(el.value) : el.value;
  });
  return opts;
}

/* -------------------------------------------------------------------------
   1. Client-Side Image & PDF Conversion
   ------------------------------------------------------------------------- */
async function convertImageClient(file, targetExt, opts) {
  const img = await new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file);
    const el = new Image();
    el.onload = () => { URL.revokeObjectURL(url); resolve(el); };
    el.onerror = (e) => { URL.revokeObjectURL(url); reject(e); };
    el.src = url;
  });

  let w = img.naturalWidth || 800;
  let h = img.naturalHeight || 600;
  const scalePct = opts.scale_percent || 100;

  if (scalePct !== 100) {
    w = Math.max(1, Math.round(w * (scalePct / 100)));
    h = Math.max(1, Math.round(h * (scalePct / 100)));
  } else if (opts.width || opts.height) {
    const rw = opts.width;
    const rh = opts.height;
    if (opts.keep_aspect !== false) {
      if (rw && rh) {
        const ratio = Math.min(rw / w, rh / h);
        w = Math.max(1, Math.round(w * ratio));
        h = Math.max(1, Math.round(h * ratio));
      } else if (rw) {
        h = Math.max(1, Math.round(h * (rw / w)));
        w = rw;
      } else {
        w = Math.max(1, Math.round(w * (rh / h)));
        h = rh;
      }
    } else {
      w = rw || w;
      h = rh || h;
    }
  }

  const rot = Number(opts.rotate || 0) % 360;
  const swap = rot === 90 || rot === 270;
  const canvas = document.createElement('canvas');
  canvas.width = swap ? h : w;
  canvas.height = swap ? w : h;
  const ctx = canvas.getContext('2d');

  if (targetExt === 'jpg' || targetExt === 'jpeg' || targetExt === 'pdf') {
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
  }

  const filters = [];
  if (opts.brightness && opts.brightness !== 100) filters.push(`brightness(${opts.brightness}%)`);
  if (opts.contrast && opts.contrast !== 100) filters.push(`contrast(${opts.contrast}%)`);
  if (opts.grayscale) filters.push('grayscale(1)');
  if (opts.sepia) filters.push('sepia(1)');
  if (opts.invert) filters.push('invert(1)');
  if (opts.blur > 0) filters.push(`blur(${opts.blur}px)`);
  if (filters.length) ctx.filter = filters.join(' ');

  ctx.save();
  ctx.translate(canvas.width / 2, canvas.height / 2);
  ctx.rotate((rot * Math.PI) / 180);
  ctx.scale(opts.flip_h ? -1 : 1, 1);
  ctx.drawImage(img, -w / 2, -h / 2, w, h);
  ctx.restore();

  const quality = Math.max(0.05, Math.min(1, (opts.quality || 88) / 100));

  if (targetExt === 'pdf') {
    const jpgBlob = await canvasToBlob(canvas, 'image/jpeg', quality);
    const jpgBytes = await jpgBlob.arrayBuffer();
    const pdfDoc = await window.PDFLib.PDFDocument.create();
    const jpgImg = await pdfDoc.embedJpg(jpgBytes);
    const page = pdfDoc.addPage([jpgImg.width, jpgImg.height]);
    page.drawImage(jpgImg, { x: 0, y: 0, width: jpgImg.width, height: jpgImg.height });
    const pdfBytes = await pdfDoc.save();
    return { blob: new Blob([pdfBytes], { type: 'application/pdf' }), ext: 'pdf' };
  }

  if (targetExt === 'bmp') {
    const bmpBuf = encodeCanvasBmp(canvas);
    return { blob: new Blob([bmpBuf], { type: 'image/bmp' }), ext: 'bmp' };
  }

  if (targetExt === 'ico') {
    const icoCanvas = document.createElement('canvas');
    icoCanvas.width = 128; icoCanvas.height = 128;
    icoCanvas.getContext('2d').drawImage(canvas, 0, 0, 128, 128);
    const pngBlob = await canvasToBlob(icoCanvas, 'image/png', 1);
    const icoBuf = await wrapPngAsIco(await pngBlob.arrayBuffer(), 128, 128);
    return { blob: new Blob([icoBuf], { type: 'image/x-icon' }), ext: 'ico' };
  }

  const mime = targetExt === 'jpg' || targetExt === 'jpeg' ? 'image/jpeg'
    : targetExt === 'webp' ? 'image/webp' : 'image/png';

  if (opts.target_kb && (mime === 'image/jpeg' || mime === 'image/webp')) {
    const targetBytes = opts.target_kb * 1024;
    let lo = 0.05, hi = quality, best = null;
    for (let step = 0; step < 7; step++) {
      const mid = (lo + hi) / 2;
      const b = await canvasToBlob(canvas, mime, mid);
      if (b.size <= targetBytes) { best = b; lo = mid; }
      else { hi = mid; }
    }
    return { blob: best || await canvasToBlob(canvas, mime, 0.05), ext: targetExt };
  }

  return { blob: await canvasToBlob(canvas, mime, quality), ext: targetExt };
}

function canvasToBlob(canvas, mime, quality) {
  return new Promise((resolve) => canvas.toBlob(resolve, mime, quality));
}

function encodeCanvasBmp(canvas) {
  const { width: w, height: h } = canvas;
  const data = canvas.getContext('2d').getImageData(0, 0, w, h).data;
  const rowSize = Math.floor((24 * w + 31) / 32) * 4;
  const pixelSize = rowSize * h;
  const buf = new ArrayBuffer(54 + pixelSize);
  const dv = new DataView(buf);
  dv.setUint8(0, 0x42); dv.setUint8(1, 0x4d);
  dv.setUint32(2, 54 + pixelSize, true);
  dv.setUint32(10, 54, true);
  dv.setUint32(14, 40, true);
  dv.setInt32(18, w, true);
  dv.setInt32(22, h, true);
  dv.setUint16(26, 1, true);
  dv.setUint16(28, 24, true);
  dv.setUint32(34, pixelSize, true);
  for (let y = 0; y < h; y++) {
    const srcRow = (h - 1 - y) * w * 4;
    const dstRow = 54 + y * rowSize;
    for (let x = 0; x < w; x++) {
      dv.setUint8(dstRow + x * 3, data[srcRow + x * 4 + 2]);
      dv.setUint8(dstRow + x * 3 + 1, data[srcRow + x * 4 + 1]);
      dv.setUint8(dstRow + x * 3 + 2, data[srcRow + x * 4]);
    }
  }
  return buf;
}

async function wrapPngAsIco(pngBuf, w, h) {
  const out = new ArrayBuffer(22 + pngBuf.byteLength);
  const dv = new DataView(out);
  dv.setUint16(0, 0, true); dv.setUint16(2, 1, true); dv.setUint16(4, 1, true);
  dv.setUint8(6, w >= 256 ? 0 : w); dv.setUint8(7, h >= 256 ? 0 : h);
  dv.setUint16(10, 1, true); dv.setUint16(12, 32, true);
  dv.setUint32(14, pngBuf.byteLength, true); dv.setUint32(18, 22, true);
  new Uint8Array(out, 22).set(new Uint8Array(pngBuf));
  return out;
}

async function convertPdfClient(file, targetExt, opts) {
  const buf = await file.arrayBuffer();
  const pdf = await window.pdfjsLib.getDocument({ data: buf }).promise;
  const total = pdf.numPages;
  const pages = parsePageRange(opts.page_range || '', total);

  if (targetExt === 'txt') {
    const chunks = [];
    for (const p of pages) {
      const page = await pdf.getPage(p);
      const tc = await page.getTextContent();
      chunks.push(`--- Page ${p} ---\n` + tc.items.map((i) => i.str).join(' '));
    }
    return { blob: new Blob([chunks.join('\n\n')], { type: 'text/plain' }), ext: 'txt' };
  }

  const scale = Number(opts.pdf_scale || 2);
  const imgExt = targetExt === 'zip' ? 'png' : targetExt;
  const mime = imgExt === 'jpg' ? 'image/jpeg' : imgExt === 'webp' ? 'image/webp' : 'image/png';

  const renderPageBlob = async (pageNum) => {
    const page = await pdf.getPage(pageNum);
    const vp = page.getViewport({ scale });
    const canvas = document.createElement('canvas');
    canvas.width = vp.width; canvas.height = vp.height;
    const ctx = canvas.getContext('2d');
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    await page.render({ canvasContext: ctx, viewport: vp }).promise;
    return canvasToBlob(canvas, mime, 0.9);
  };

  if (pages.length === 1 && targetExt !== 'zip') {
    return { blob: await renderPageBlob(pages[0]), ext: imgExt };
  }

  const zip = new window.JSZip();
  for (let i = 0; i < pages.length; i++) {
    setProgress(15 + Math.round((i / pages.length) * 80), `Rendering PDF page ${pages[i]} of ${total}…`);
    const b = await renderPageBlob(pages[i]);
    zip.file(`page_${String(pages[i]).padStart(3, '0')}.${imgExt}`, b);
  }
  return { blob: await zip.generateAsync({ type: 'blob' }), ext: 'zip' };
}

function parsePageRange(spec, total) {
  if (!spec.trim()) return Array.from({ length: total }, (_, i) => i + 1);
  const out = new Set();
  for (const part of spec.split(',')) {
    const p = part.trim();
    if (!p) continue;
    if (p.includes('-')) {
      const [aS, bS] = p.split('-');
      const a = Math.max(1, Number(aS) || 1);
      const b = Math.min(total, Number(bS) || total);
      for (let i = a; i <= b; i++) out.add(i);
    } else {
      const n = Number(p);
      if (n >= 1 && n <= total) out.add(n);
    }
  }
  return out.size ? Array.from(out) : Array.from({ length: total }, (_, i) => i + 1);
}

/* -------------------------------------------------------------------------
   2. Client-Side Data & Document Conversion
   ------------------------------------------------------------------------- */
async function convertDataOrDocClient(file, sourceExt, targetExt) {
  const raw = await file.text();
  if (FORMAT_GROUPS.data.includes(sourceExt)) {
    const data = parseData(raw, sourceExt);
    if (targetExt === 'pdf') return { blob: await textToPdfBlob(JSON.stringify(data, null, 2)), ext: 'pdf' };
    const outText = serializeData(data, targetExt, getStem(file.name));
    return { blob: new Blob([outText], { type: MIME_MAP[targetExt] || 'text/plain' }), ext: targetExt };
  }

  let html = raw;
  let plain = raw;
  if (sourceExt === 'md') {
    html = window.marked ? window.marked.parse(raw) : `<pre>${escHtml(raw)}</pre>`;
    plain = html.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim();
  } else if (sourceExt === 'html' || sourceExt === 'htm') {
    const doc = new DOMParser().parseFromString(raw, 'text/html');
    plain = doc.body.textContent || '';
  } else {
    html = `<pre>${escHtml(raw)}</pre>`;
  }

  if (targetExt === 'txt') return { blob: new Blob([plain], { type: 'text/plain' }), ext: 'txt' };
  if (targetExt === 'md') return { blob: new Blob([plain], { type: 'text/markdown' }), ext: 'md' };
  if (targetExt === 'html') {
    const wrapped = `<!DOCTYPE html><html><head><meta charset="utf-8"><title>${escHtml(getStem(file.name))}</title></head><body>${html}</body></html>`;
    return { blob: new Blob([wrapped], { type: 'text/html' }), ext: 'html' };
  }
  if (targetExt === 'pdf') return { blob: await textToPdfBlob(plain), ext: 'pdf' };
  return { blob: new Blob([plain], { type: 'text/plain' }), ext: targetExt };
}

function parseData(raw, ext) {
  if (ext === 'json') return JSON.parse(raw);
  if (ext === 'yaml' || ext === 'yml') return window.jsyaml.load(raw);
  if (ext === 'csv' || ext === 'tsv') {
    const delim = ext === 'tsv' ? '\t' : ',';
    const lines = raw.split(/\r?\n/).filter((l) => l.trim());
    if (!lines.length) return [];
    const splitLine = (line) => line.split(delim).map((s) => s.replace(/^"|"$/g, '').trim());
    const headers = splitLine(lines[0]);
    return lines.slice(1).map((l) => {
      const cols = splitLine(l);
      const obj = {};
      headers.forEach((h, i) => { obj[h] = cols[i] ?? ''; });
      return obj;
    });
  }
  if (ext === 'xml') {
    const doc = new DOMParser().parseFromString(raw, 'application/xml');
    return Array.from(doc.documentElement.children).map((el) => {
      const o = {};
      Array.from(el.children).forEach((c) => { o[c.tagName] = c.textContent; });
      return Object.keys(o).length ? o : { [el.tagName]: el.textContent };
    });
  }
  return { content: raw };
}

function serializeData(data, targetExt, title) {
  if (targetExt === 'json' || targetExt === 'txt') return JSON.stringify(data, null, 2);
  if (targetExt === 'yaml') return window.jsyaml.dump(data);
  const rows = Array.isArray(data) ? data : [data];
  const cols = Array.from(new Set(rows.flatMap((r) => (r && typeof r === 'object' ? Object.keys(r) : ['value']))));
  if (targetExt === 'csv' || targetExt === 'tsv') {
    const d = targetExt === 'tsv' ? '\t' : ',';
    const esc = (v) => { const s = String(v ?? ''); return s.includes(d) || s.includes('"') ? `"${s.replace(/"/g, '""')}"` : s; };
    return [cols.join(d), ...rows.map((r) => cols.map((c) => esc(r?.[c])).join(d))].join('\n');
  }
  if (targetExt === 'md') {
    return [
      `| ${cols.join(' | ')} |`,
      `| ${cols.map(() => '---').join(' | ')} |`,
      ...rows.map((r) => `| ${cols.map((c) => String(r?.[c] ?? '')).join(' | ')} |`),
    ].join('\n');
  }
  if (targetExt === 'html') {
    const th = cols.map((c) => `<th>${escHtml(c)}</th>`).join('');
    const trs = rows.map((r) => `<tr>${cols.map((c) => `<td>${escHtml(String(r?.[c] ?? ''))}</td>`).join('')}</tr>`).join('');
    return `<!DOCTYPE html><html><head><meta charset="utf-8"><title>${escHtml(title)}</title></head><body><table border="1" cellspacing="0" cellpadding="6"><thead><tr>${th}</tr></thead><tbody>${trs}</tbody></table></body></html>`;
  }
  if (targetExt === 'xml') {
    const items = rows.map((r) => `  <item>\n${cols.map((c) => `    <${c}>${escHtml(String(r?.[c] ?? ''))}</${c}>`).join('\n')}\n  </item>`).join('\n');
    return `<?xml version="1.0" encoding="UTF-8"?>\n<root>\n${items}\n</root>`;
  }
  return JSON.stringify(data, null, 2);
}

async function textToPdfBlob(text) {
  const pdfDoc = await window.PDFLib.PDFDocument.create();
  const font = await pdfDoc.embedFont(window.PDFLib.StandardFonts.Helvetica);
  const lines = text.split(/\r?\n/).flatMap((l) => (l.match(/.{1,85}/g) || ['']));
  let page = pdfDoc.addPage([595, 842]);
  let y = 800;
  for (const line of lines) {
    if (y < 45) { page = pdfDoc.addPage([595, 842]); y = 800; }
    page.drawText(line.replace(/[^\x20-\x7E]/g, '?'), { x: 42, y, size: 10.5, font });
    y -= 15;
  }
  return new Blob([await pdfDoc.save()], { type: 'application/pdf' });
}

function escHtml(s) {
  return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

/* -------------------------------------------------------------------------
   3. Client-Side Video & Audio via FFmpeg.wasm (single-thread, GitHub Pages safe)
   ------------------------------------------------------------------------- */
async function fetchBlobWithProgress(urls, mimeType, label) {
  let lastErr;
  for (const url of urls) {
    try {
      const resp = await fetch(url);
      if (!resp.ok) throw new Error(`HTTP ${resp.status} fetching ${url}`);
      const total = Number(resp.headers.get('content-length')) || 32100000;
      if (!resp.body) {
        const buf = await resp.arrayBuffer();
        return URL.createObjectURL(new Blob([buf], { type: mimeType }));
      }
      const reader = resp.body.getReader();
      const chunks = [];
      let loaded = 0;
      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        chunks.push(value);
        loaded += value.byteLength;
        if (label) {
          const pct = Math.min(85, Math.max(10, Math.round((loaded / total) * 85)));
          const mb = (loaded / (1024 * 1024)).toFixed(1);
          const totalMb = (total / (1024 * 1024)).toFixed(1);
          setProgress(pct, `${label}: ${mb} / ${totalMb} MB…`);
        }
      }
      return URL.createObjectURL(new Blob(chunks, { type: mimeType }));
    } catch (err) {
      lastErr = err;
    }
  }
  throw lastErr || new Error(`Failed to fetch ${label || 'FFmpeg core'}`);
}

async function ensureFfmpeg() {
  if (state.ffmpeg) return state.ffmpeg;
  if (state.ffmpegLoading) return state.ffmpegLoading;

  state.ffmpegLoading = (async () => {
    try {
      setProgress(8, 'Initializing FFmpeg WebAssembly engine…');
      const { FFmpeg } = await import('./vendor/ffmpeg/index.js');

      const ffmpeg = new FFmpeg();
      ffmpeg.on('progress', ({ progress }) => {
        const pct = Math.max(20, Math.min(98, Math.round((progress || 0) * 100)));
        setProgress(pct, `FFmpeg processing… ${pct}%`);
      });

      const jsUrls = [
        'https://cdn.jsdelivr.net/npm/@ffmpeg/core@0.12.6/dist/esm/ffmpeg-core.js',
        'https://unpkg.com/@ffmpeg/core@0.12.6/dist/esm/ffmpeg-core.js',
      ];
      const wasmUrls = [
        'https://cdn.jsdelivr.net/npm/@ffmpeg/core@0.12.6/dist/esm/ffmpeg-core.wasm',
        'https://unpkg.com/@ffmpeg/core@0.12.6/dist/esm/ffmpeg-core.wasm',
      ];

      const coreURL = await fetchBlobWithProgress(jsUrls, 'text/javascript', null);
      const wasmURL = await fetchBlobWithProgress(wasmUrls, 'application/wasm', 'Downloading FFmpeg WASM');

      setProgress(90, 'Starting FFmpeg WebAssembly worker…');
      await Promise.race([
        ffmpeg.load({ coreURL, wasmURL }),
        new Promise((_, reject) => setTimeout(() => reject(new Error('FFmpeg WASM worker timed out')), 45000)),
      ]);
      state.ffmpeg = ffmpeg;
      return ffmpeg;
    } catch (err) {
      state.ffmpegLoading = null;
      throw err;
    }
  })();

  return state.ffmpegLoading;
}

async function convertMediaClient(file, sourceExt, targetExt, opts) {
  const ffmpeg = await ensureFfmpeg();
  const inName = `input.${sourceExt || 'bin'}`;
  const outName = `output.${targetExt}`;
  await ffmpeg.writeFile(inName, new Uint8Array(await file.arrayBuffer()));

  const args = ['-y'];
  if (opts.start_time) args.push('-ss', String(opts.start_time));
  if (opts.end_time) args.push('-to', String(opts.end_time));
  args.push('-i', inName);

  const audioTargets = new Set(FORMAT_GROUPS.audio);
  if (['png', 'jpg', 'webp'].includes(targetExt)) {
    args.push('-vframes', '1', outName);
  } else if (audioTargets.has(targetExt)) {
    args.push('-vn');
    if (opts.volume_db && Number(opts.volume_db) !== 0) args.push('-af', `volume=${opts.volume_db}dB`);
    if (opts.sample_rate) args.push('-ar', String(opts.sample_rate));
    if (opts.channels) args.push('-ac', String(opts.channels));
    if (targetExt === 'mp3') args.push('-c:a', 'libmp3lame', '-b:a', opts.audio_bitrate || '192k');
    else if (targetExt === 'wav') args.push('-c:a', 'pcm_s16le');
    else if (targetExt === 'flac') args.push('-c:a', 'flac');
    else if (targetExt === 'aac' || targetExt === 'm4a') args.push('-c:a', 'aac', '-b:a', opts.audio_bitrate || '192k');
    else if (targetExt === 'ogg') args.push('-c:a', 'libvorbis', '-b:a', opts.audio_bitrate || '192k');
    else if (targetExt === 'opus') args.push('-c:a', 'libopus', '-b:a', opts.audio_bitrate || '128k');
    args.push(outName);
  } else if (targetExt === 'gif') {
    const fps = opts.fps || 12;
    const w = opts.width || 480;
    args.push('-vf', `fps=${fps},scale=${w}:-1:flags=lanczos`, '-loop', '0', outName);
  } else {
    const vf = [];
    if (opts.width || opts.height) vf.push(`scale=${opts.width || -2}:${opts.height || -2}:force_original_aspect_ratio=decrease`);
    vf.push('scale=trunc(iw/2)*2:trunc(ih/2)*2');
    args.push('-vf', vf.join(','));
    if (opts.fps) args.push('-r', String(opts.fps));
    if (opts.remove_audio) args.push('-an');
    if (targetExt === 'webm') args.push('-c:v', 'libvpx', '-b:v', '1M', '-c:a', 'libvorbis');
    else args.push('-c:v', 'libx264', '-preset', 'veryfast', '-crf', String(opts.crf || 24), '-pix_fmt', 'yuv420p', '-c:a', 'aac');
    args.push(outName);
  }

  const logs = [];
  const logHandler = ({ message }) => { if (message) logs.push(message); };
  ffmpeg.on('log', logHandler);
  try {
    setProgress(92, 'Converting media with FFmpeg WebAssembly…');
    const rc = await ffmpeg.exec(args);
    if (rc !== 0) {
      throw new Error(`FFmpeg exited with code ${rc}:\n${logs.slice(-10).join('\n')}`);
    }
    const outBytes = await ffmpeg.readFile(outName);
    await ffmpeg.deleteFile(inName).catch(() => {});
    await ffmpeg.deleteFile(outName).catch(() => {});
    return { blob: new Blob([outBytes.buffer], { type: MIME_MAP[targetExt] || 'application/octet-stream' }), ext: targetExt };
  } finally {
    ffmpeg.off('log', logHandler);
  }
}

/* -------------------------------------------------------------------------
   Dispatchers & Batch
   ------------------------------------------------------------------------- */
async function convertAnyClient(file, targetExt, opts) {
  const sourceExt = getExt(file.name);
  const cat = getCategory(sourceExt);

  if (targetExt === 'zip' && sourceExt !== 'pdf') {
    const zip = new window.JSZip();
    zip.file(file.name, file);
    return { blob: await zip.generateAsync({ type: 'blob' }), ext: 'zip' };
  }
  if (cat === 'video' || cat === 'audio' || (sourceExt === 'gif' && ['mp4', 'webm'].includes(targetExt))) {
    return convertMediaClient(file, sourceExt, targetExt, opts);
  }
  if (cat === 'image') {
    return convertImageClient(file, targetExt, opts);
  }
  if (sourceExt === 'pdf') {
    return convertPdfClient(file, targetExt, opts);
  }
  return convertDataOrDocClient(file, sourceExt, targetExt);
}

async function runSingleConvert() {
  if (!state.singleFile || !state.selectedTarget) return;
  $('singleError').classList.add('hidden');
  $('singleResult').classList.add('hidden');
  setProgress(20, 'Converting file in browser…');
  $('convertBtn').disabled = true;

  try {
    const opts = collectOptions();
    const { blob, ext } = await convertAnyClient(state.singleFile, state.selectedTarget, opts);
    const outName = `${getStem(state.singleFile.name)}_converted.${ext}`;
    const url = URL.createObjectURL(blob);

    $('singleResult').classList.remove('hidden');
    $('resultFilename').textContent = outName;
    $('resultDownloadBtn').href = url;
    $('resultDownloadBtn').download = outName;

    const delta = state.singleFile.size > 0
      ? Math.round(((blob.size - state.singleFile.size) / state.singleFile.size) * 100)
      : 0;
    const deltaText = delta <= 0 ? `${Math.abs(delta)}% smaller` : `+${delta}% larger`;
    $('sizeCompare').innerHTML = `${formatBytes(state.singleFile.size)} → <strong>${formatBytes(blob.size)}</strong> (${deltaText})`;

    renderResultPreview(blob, url, MIME_MAP[ext] || blob.type);
    state.history.unshift({ output_filename: outName, original_size: state.singleFile.size, output_size: blob.size, download_url: url });
    renderHistory();
  } catch (err) {
    $('singleError').textContent = err.message || String(err);
    $('singleError').classList.remove('hidden');
  } finally {
    $('singleProgress').classList.add('hidden');
    $('convertBtn').disabled = false;
  }
}

function renderResultPreview(blob, url, mime) {
  const box = $('resultPreviewBox');
  const content = $('resultPreviewContent');
  content.innerHTML = '';

  if (mime.startsWith('image/')) {
    const img = document.createElement('img'); img.src = url; content.appendChild(img); box.classList.remove('hidden');
  } else if (mime.startsWith('video/')) {
    const v = document.createElement('video'); v.src = url; v.controls = true; content.appendChild(v); box.classList.remove('hidden');
  } else if (mime.startsWith('audio/')) {
    const a = document.createElement('audio'); a.src = url; a.controls = true; content.appendChild(a); box.classList.remove('hidden');
  } else if (mime.startsWith('text/') || mime === 'application/json' || mime === 'application/xml') {
    blob.text().then((txt) => {
      const pre = document.createElement('pre'); pre.textContent = txt.slice(0, 2000); content.appendChild(pre); box.classList.remove('hidden');
    });
  } else {
    box.classList.add('hidden');
  }
}

function renderHistory() {
  const card = $('historyCard');
  const list = $('historyList');
  if (!state.history.length) { card.classList.add('hidden'); return; }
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

  const mode = $('batchMode').value;
  const target = $('batchTargetExt').value;
  const opts = {};
  if ($('batchWidth').value) opts.width = Number($('batchWidth').value);
  if ($('batchQuality').value) opts.quality = Number($('batchQuality').value);

  try {
    let outBlob;
    let outName;

    if (mode === 'merge_pdf') {
      const merged = await window.PDFLib.PDFDocument.create();
      for (const f of state.batchFiles) {
        const ext = getExt(f.name);
        if (ext === 'pdf') {
          const src = await window.PDFLib.PDFDocument.load(await f.arrayBuffer());
          const pages = await merged.copyPages(src, src.getPageIndices());
          pages.forEach((p) => merged.addPage(p));
        } else {
          const { blob } = await convertImageClient(f, 'pdf', opts);
          const src = await window.PDFLib.PDFDocument.load(await blob.arrayBuffer());
          const pages = await merged.copyPages(src, src.getPageIndices());
          pages.forEach((p) => merged.addPage(p));
        }
      }
      outBlob = new Blob([await merged.save()], { type: 'application/pdf' });
      outName = 'omniconvert_merged.pdf';
    } else if (mode === 'pack_archive') {
      const zip = new window.JSZip();
      state.batchFiles.forEach((f) => zip.file(f.name, f));
      outBlob = await zip.generateAsync({ type: 'blob' });
      outName = 'omniconvert_packed.zip';
    } else {
      const zip = new window.JSZip();
      for (let i = 0; i < state.batchFiles.length; i++) {
        const f = state.batchFiles[i];
        const { blob, ext } = await convertAnyClient(f, target, opts);
        zip.file(`${getStem(f.name)}.${ext}`, blob);
      }
      outBlob = await zip.generateAsync({ type: 'blob' });
      outName = `omniconvert_batch_${target}.zip`;
    }

    const url = URL.createObjectURL(outBlob);
    $('batchResult').classList.remove('hidden');
    $('batchResult').innerHTML = `
      <div class="result-head">
        <div>
          <span class="badge badge-success">BATCH COMPLETE</span>
          <h3>${outName} (${formatBytes(outBlob.size)})</h3>
        </div>
        <a class="btn btn-primary" href="${url}" download="${outName}">⬇ Download Output</a>
      </div>
    `;
  } catch (err) {
    $('batchError').textContent = err.message || String(err);
    $('batchError').classList.remove('hidden');
  } finally {
    $('runBatchBtn').disabled = false;
    $('runBatchBtn').textContent = 'Run Batch Job';
  }
}

function renderMatrix() {
  $('matrixGrid').innerHTML = Object.entries(FORMAT_GROUPS).map(([cat, list]) => `
    <div class="matrix-card">
      <h3>${cat} (${list.length} formats)</h3>
      <div class="matrix-tags">
        ${list.map((ext) => `<span class="matrix-tag">.${ext}</span>`).join('')}
      </div>
    </div>
  `).join('');
}

init();
