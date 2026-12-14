'use strict';

// File manager of Classy's Wireless PC Upload. Every name from the player goes
// into the page through textContent, and every parameter through encodeURIComponent.

const AUDIO_EXT = ['mp3', 'flac', 'wav', 'ogg', 'opus', 'm4a', 'aac'];
const AIFF_EXT = ['aif', 'aiff', 'aifc'];
const IMAGE_EXT = ['jpg', 'jpeg', 'png', 'webp', 'gif'];
const TEXT_EXT = ['json', 'txt', 'xml', 'ini', 'md', 'm3u', 'm3u8', 'eq'];

// Safari plays AIFF; Chrome and Firefox do not, so there an AIFF file only gets its Download button.
const canPlayAiff = !!document.createElement('audio').canPlayType('audio/aiff');

function extensionOf(name) {
  const dot = name.lastIndexOf('.');
  return dot < 0 ? '' : name.slice(dot + 1).toLowerCase();
}

function isAudio(name) {
  const ext = extensionOf(name);
  return AUDIO_EXT.includes(ext) || (canPlayAiff && AIFF_EXT.includes(ext));
}
const isImage = (name) => IMAGE_EXT.includes(extensionOf(name));
const isText = (name) => TEXT_EXT.includes(extensionOf(name));

// ---- Paths and requests ----

const $ = (id) => document.getElementById(id);

let currentDir = '';   // web path of the open folder; '' is the top level (the storages)
let listToken = 0;     // only the newest list request may change the page

function join(dir, name) {
  return dir ? dir + '/' + name : name;
}

function parentOf(path) {
  const slash = path.lastIndexOf('/');
  return slash < 0 ? '' : path.slice(0, slash);
}

function query(params) {
  return Object.keys(params)
    .map((key) => encodeURIComponent(key) + '=' + encodeURIComponent(params[key]))
    .join('&');
}

function apiUrl(route, params) {
  return '/api/' + route + '?' + query(params);
}

class HttpError extends Error {
  constructor(status, text) {
    super('Error ' + status + (text ? ' ' + text : ''));
    this.status = status;
  }
}

async function call(method, route, params, body) {
  const response = await fetch(apiUrl(route, params), { method, body });
  if (!response.ok) throw new HttpError(response.status, response.statusText);
  return response;
}

// ---- Status line ----

function setStatus(text, kind) {
  const line = $('status');
  line.textContent = text || '';
  line.className = 'status' + (kind ? ' ' + kind : '');
}

function showError(what, error) {
  setStatus(what + ': ' + (error && error.message ? error.message : 'request failed'), 'error');
}

// ---- Icons (fixed markup, never mixed with names) ----

const ICONS = {
  storage: '<svg viewBox="0 0 24 24"><rect x="3" y="6" width="18" height="12" rx="2"/><circle cx="17" cy="12" r="1.3" class="fill"/><path d="M6 12h6"/></svg>',
  card: '<svg viewBox="0 0 24 24"><path d="M7 3h7l4 4v14H7z"/><path d="M10 6v3M12.5 6v3M15 8v1"/></svg>',
  folder: '<svg viewBox="0 0 24 24"><path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/></svg>',
  up: '<svg viewBox="0 0 24 24"><path d="M12 19V5M6 11l6-6 6 6"/></svg>',
  audio: '<svg viewBox="0 0 24 24"><circle cx="7" cy="17" r="3"/><circle cx="17" cy="15" r="3"/><path d="M10 17V5l10-2v12"/></svg>',
  text: '<svg viewBox="0 0 24 24"><path d="M6 3h9l4 4v14H6z"/><path d="M9 11h7M9 14h7M9 17h4"/></svg>',
  file: '<svg viewBox="0 0 24 24"><path d="M6 3h9l4 4v14H6z"/><path d="M14 3v5h5"/></svg>'
};

function icon(name) {
  const span = document.createElement('span');
  span.className = 'icon';
  span.innerHTML = ICONS[name];
  return span;
}

// ---- Listing ----

async function openFolder(path) {
  const token = ++listToken;
  let entries;
  try {
    entries = await (await call('GET', 'list', { dir: path })).json();
  } catch (error) {
    if (token !== listToken) return;
    showError('Could not open ' + (path || '/'), error);
    // A storage that cannot open (the card was taken out): back to the storages.
    // A folder that cannot open: stay where the page was.
    if (path && !path.includes('/')) openFolder('');
    return;
  }
  if (token !== listToken) return;
  // Chosen files belong to the folder they were chosen in: they must not go into another one.
  if (path !== currentDir) clearPicker();
  currentDir = path;
  render(entries);
}

function reload() {
  return openFolder(currentDir);
}

function button(label, className, onClick) {
  const b = document.createElement('button');
  b.type = 'button';
  b.className = 'btn btn-small' + (className ? ' ' + className : '');
  b.textContent = label;
  b.addEventListener('click', (event) => {
    event.stopPropagation();
    onClick();
  });
  return b;
}

function row(iconNode, name, extraClass) {
  const li = document.createElement('li');
  li.className = 'row' + (extraClass ? ' ' + extraClass : '');
  li.appendChild(iconNode);
  const label = document.createElement('span');
  label.className = 'name';
  label.textContent = name;
  li.appendChild(label);
  return li;
}

function chevron(li) {
  const c = document.createElement('span');
  c.className = 'chevron';
  c.textContent = '›';
  li.appendChild(c);
}

function render(entries) {
  const atTop = currentDir === '';
  $('path').textContent = '/' + currentDir;
  $('tools').hidden = atTop;
  $('topHint').hidden = !atTop;

  const list = $('list');
  list.textContent = '';

  if (!atTop) {
    const up = row(icon('up'), '..', 'row-up');
    up.title = 'Up one level';
    up.addEventListener('click', () => openFolder(parentOf(currentDir)));
    list.appendChild(up);
  }

  for (const entry of entries) {
    list.appendChild(entry.storage ? storageRow(entry) : entry.isDir ? folderRow(entry) : fileRow(entry));
  }

  if (!atTop && entries.length === 0) {
    const empty = document.createElement('li');
    empty.className = 'empty';
    empty.textContent = 'This folder is empty';
    list.appendChild(empty);
  }
}

function storageRow(entry) {
  const li = row(icon(entry.name === 'SD Card' ? 'card' : 'storage'), entry.name, 'row-link');
  chevron(li);
  li.addEventListener('click', () => openFolder(entry.name));
  return li;
}

function folderRow(entry) {
  const path = join(currentDir, entry.name);
  const li = row(icon('folder'), entry.name, 'row-link');
  li.appendChild(actions([
    button('Rename', '', () => renameEntry(entry)),
    button('Delete', 'btn-danger', () => deleteEntry(entry))
  ]));
  chevron(li);
  li.addEventListener('click', () => openFolder(path));
  return li;
}

function fileRow(entry) {
  const name = entry.name;
  const path = join(currentDir, name);
  let lead;
  if (isImage(name)) {
    lead = document.createElement('img');
    lead.className = 'thumb';
    lead.loading = 'lazy';
    lead.alt = '';
    lead.src = apiUrl('file', { path });
  } else {
    lead = icon(isAudio(name) ? 'audio' : isText(name) ? 'text' : 'file');
  }
  const li = row(lead, name);

  const tools = [];
  if (isText(name)) tools.push(button('Edit', '', () => openEditor(path, name)));
  const download = document.createElement('a');
  download.className = 'btn btn-small';
  download.textContent = 'Download';
  download.href = apiUrl('download', { path });
  download.setAttribute('download', name);
  download.addEventListener('click', (event) => event.stopPropagation());
  tools.push(download);
  tools.push(button('Rename', '', () => renameEntry(entry)));
  tools.push(button('Delete', 'btn-danger', () => deleteEntry(entry)));
  li.appendChild(actions(tools));

  if (isImage(name)) {
    li.classList.add('row-link');
    li.addEventListener('click', () => window.open(apiUrl('file', { path }), '_blank'));
  } else if (isAudio(name)) {
    li.classList.add('row-link');
    li.addEventListener('click', () => playAudio(path, name));
  }
  return li;
}

function actions(nodes) {
  const box = document.createElement('span');
  box.className = 'actions';
  for (const node of nodes) box.appendChild(node);
  return box;
}

// ---- Rename, delete, new folder ----

async function renameEntry(entry) {
  const newName = prompt('Rename "' + entry.name + '" to:', entry.name);
  if (newName === null) return;
  const trimmed = newName.trim();
  if (!trimmed || trimmed === entry.name) return;
  try {
    await call('POST', 'rename', { dir: currentDir, old: entry.name, new: trimmed });
    setStatus('Renamed to ' + trimmed, 'ok');
  } catch (error) {
    showError('Could not rename ' + entry.name, error);
  }
  reload();
}

async function deleteEntry(entry) {
  const what = entry.isDir ? 'the folder "' + entry.name + '" and everything in it' : '"' + entry.name + '"';
  if (!confirm('Delete ' + what + '? This cannot be undone.')) return;
  try {
    await call('POST', 'delete', { path: join(currentDir, entry.name) });
    setStatus('Deleted ' + entry.name, 'ok');
  } catch (error) {
    showError('Could not delete ' + entry.name, error);
  }
  reload();
}

$('folderForm').addEventListener('submit', async (event) => {
  event.preventDefault();
  const field = $('folderName');
  const name = field.value.trim();
  if (!name || !currentDir) return;
  try {
    await call('POST', 'create', { dir: currentDir, name });
    field.value = '';
    setStatus('Made folder ' + name, 'ok');
  } catch (error) {
    showError('Could not make folder ' + name, error);
  }
  reload();
});

// ---- Upload ----

let uploading = false;

function sendFile(file, dir, onProgress) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('POST', apiUrl('upload', { dir, name: file.name }));
    xhr.upload.onprogress = (event) => {
      if (event.lengthComputable) onProgress(Math.floor((event.loaded * 100) / event.total));
    };
    xhr.onload = () => (xhr.status >= 200 && xhr.status < 300
      ? resolve()
      : reject(new HttpError(xhr.status, xhr.statusText)));
    xhr.onerror = () => reject(new Error('connection lost'));
    xhr.send(file);
  });
}

// jobs: [{ file, sub }], sub is the folder under base ('' for base itself). base is the folder that
// was open when the upload started or the files were dropped: opening another one later changes nothing.
async function uploadAll(jobs, base) {
  if (!jobs.length) return;
  if (uploading) {
    setStatus('An upload is already running', 'error');
    return;
  }
  uploading = true;
  let failed = 0;
  let lastError = null;
  for (let i = 0; i < jobs.length; i++) {
    const { file, sub } = jobs[i];
    const counter = ' (' + (i + 1) + ' of ' + jobs.length + ')';
    setStatus('Uploading ' + file.name + counter, 'busy');
    try {
      await sendFile(file, join(base, sub), (percent) => {
        setStatus('Uploading ' + file.name + counter + ' ' + percent + '%', 'busy');
      });
    } catch (error) {
      failed++;
      lastError = error;
      showError('Could not upload ' + file.name, error);
    }
  }
  uploading = false;
  if (failed) {
    showError(failed + ' of ' + jobs.length + ' files failed', lastError);
  } else {
    setStatus('Uploaded ' + jobs.length + (jobs.length === 1 ? ' file' : ' files'), 'ok');
  }
  if (currentDir === base) reload();
}

function clearPicker() {
  $('filePicker').value = '';
  $('pickLabel').textContent = 'Choose files';
}

$('filePicker').addEventListener('change', () => {
  const count = $('filePicker').files.length;
  $('pickLabel').textContent = count === 0 ? 'Choose files' : count === 1 ? $('filePicker').files[0].name : count + ' files';
});

$('uploadForm').addEventListener('submit', async (event) => {
  event.preventDefault();
  const files = Array.from($('filePicker').files || []);
  if (!files.length || !currentDir) return;
  // Now, not after the upload: the user may choose the next files while it runs. If one runs already, these stay chosen.
  if (!uploading) clearPicker();
  await uploadAll(files.map((file) => ({ file, sub: '' })), currentDir);
});

// ---- Drag and drop (files and whole folders) ----

function readBatch(reader) {
  return new Promise((resolve, reject) => reader.readEntries(resolve, reject));
}

function fileOfEntry(entry) {
  return new Promise((resolve, reject) => entry.file(resolve, reject));
}

async function walk(entry, sub, jobs) {
  if (entry.isFile) {
    jobs.push({ file: await fileOfEntry(entry), sub });
  } else if (entry.isDirectory) {
    const inner = join(sub, entry.name);
    const reader = entry.createReader();
    // readEntries hands out a folder in batches; it is done when a batch is empty.
    for (;;) {
      const batch = await readBatch(reader);
      if (!batch.length) break;
      for (const child of batch) await walk(child, inner, jobs);
    }
  }
}

async function droppedJobs(dataTransfer) {
  // The entries must be taken before the first await: the drop data is gone after that.
  const items = Array.from(dataTransfer.items || []);
  const entries = items
    .filter((item) => item.kind === 'file' && typeof item.webkitGetAsEntry === 'function')
    .map((item) => item.webkitGetAsEntry())
    .filter(Boolean);
  const plainFiles = Array.from(dataTransfer.files || []);
  if (!entries.length) return plainFiles.map((file) => ({ file, sub: '' }));
  const jobs = [];
  for (const entry of entries) await walk(entry, '', jobs);
  return jobs;
}

const screenArea = $('screen');
let dragDepth = 0;

function hasFiles(event) {
  return event.dataTransfer && Array.from(event.dataTransfer.types || []).includes('Files');
}

screenArea.addEventListener('dragenter', (event) => {
  if (!hasFiles(event)) return;
  event.preventDefault();
  dragDepth++;
  screenArea.classList.add('dragging');
});

screenArea.addEventListener('dragover', (event) => {
  if (!hasFiles(event)) return;
  event.preventDefault();
  event.dataTransfer.dropEffect = currentDir ? 'copy' : 'none';
});

screenArea.addEventListener('dragleave', () => {
  dragDepth = Math.max(0, dragDepth - 1);
  if (dragDepth === 0) screenArea.classList.remove('dragging');
});

screenArea.addEventListener('drop', async (event) => {
  event.preventDefault();
  dragDepth = 0;
  screenArea.classList.remove('dragging');
  if (!currentDir) {
    setStatus('Open a storage first, then drop the files there', 'error');
    return;
  }
  const base = currentDir;   // reading a dropped folder takes a while: the user may open another one meanwhile
  let jobs;
  try {
    jobs = await droppedJobs(event.dataTransfer);
  } catch (error) {
    showError('Could not read the dropped files', error);
    return;
  }
  if (!jobs.length) {
    setStatus('Nothing to upload in what was dropped', 'error');
    return;
  }
  uploadAll(jobs, base);
});

// A drop outside the file area must not make the browser open the file.
window.addEventListener('dragover', (event) => event.preventDefault());
window.addEventListener('drop', (event) => event.preventDefault());

// ---- Player ----

function playAudio(path, name) {
  const audio = $('audio');
  $('playerName').textContent = name;
  $('player').hidden = false;
  document.body.classList.add('with-player');
  audio.src = apiUrl('file', { path });
  audio.play().catch(() => setStatus('This browser cannot play ' + name, 'error'));
}

$('playerClose').addEventListener('click', () => {
  const audio = $('audio');
  audio.pause();
  audio.removeAttribute('src');
  audio.load();
  $('player').hidden = true;
  document.body.classList.remove('with-player');
});

// ---- Text editor ----

let editingPath = null;
let editorToken = 0;   // a file that loads late must not replace the text of the file opened after it

async function openEditor(path, name) {
  const token = ++editorToken;
  try {
    const text = await (await call('GET', 'file', { path })).text();
    if (token !== editorToken) return;
    editingPath = path;
    $('editorName').textContent = name;
    $('editorText').value = text;
    $('editor').hidden = false;
    document.body.classList.add('editing');
    $('editorText').focus();
  } catch (error) {
    if (token === editorToken) showError('Could not open ' + name, error);
  }
}

function closeEditor() {
  editorToken++;
  editingPath = null;
  $('editor').hidden = true;
  $('editorText').value = '';
  document.body.classList.remove('editing');
}

$('editorCancel').addEventListener('click', closeEditor);

$('editorSave').addEventListener('click', async () => {
  if (editingPath === null) return;
  const saveButton = $('editorSave');
  saveButton.disabled = true;
  try {
    await call('POST', 'save', { path: editingPath }, $('editorText').value);
    setStatus('Saved ' + $('editorName').textContent, 'ok');
    closeEditor();
  } catch (error) {
    showError('Could not save', error);
    alert('Could not save: ' + error.message);
  } finally {
    saveButton.disabled = false;
  }
});

openFolder('');
