'use strict';
const $ = s => document.querySelector(s);
const audio = $('audio'), play = $('#play'), slider = $('input');
function update() {
  const active = !audio.paused;
  $('figure').classList.toggle('playing', active);
  play.setAttribute('aria-label', active ? 'Pause Drift' : 'Play Drift');
  $('#play path').setAttribute('d',active ? 'M5 4h5v16H5zM14 4h5v16h-5z' : 'M6 3l15 9-15 9Z');
  const t = audio.ended ? 0 : audio.currentTime;
  slider.value = t;
  $('time').textContent = '0:' + String(Math.floor(t)).padStart(2,'0');
}
for (const event of ['playing','pause','ended','timeupdate']) audio.addEventListener(event,update);
play.onclick = async () => {
  $('#error').textContent = '';
  if (!audio.paused) return audio.pause();
  try { await audio.play(); } catch { $('#error').textContent = 'Preview unavailable. Please try again.'; }
};
function seek(t) { audio.currentTime = Math.min(24, Math.max(0,t)); update(); }
slider.oninput = () => seek(Number(slider.value));
$('#back').onclick = () => seek(audio.currentTime-10);
$('#next').onclick = () => seek(audio.currentTime+10);
$('#heart').onclick = e => e.currentTarget.setAttribute('aria-pressed',String(e.currentTarget.getAttribute('aria-pressed') !== 'true'));
$('#qr').onclick = () => $('dialog').showModal();
$('#close').onclick = () => $('dialog').close();
for (const name of ['.wave','.bars']) {
  const box = $(name);
  for (let i=0;i<35;i++) {
    const bar = document.createElement('i');
    bar.style.height = (12 + 76*Math.abs(Math.sin(i*18)*Math.cos(i*.28)))+'%';
    box.append(bar);
  }
}
async function check(attempt=0) {
  const state = $('#state');
  try {
    const res = await fetch('/api/v1/android');
    if (!res.ok) throw Error();
    const data = await res.json();
    if (data.status === 'checking' && attempt < 2) return setTimeout(()=>check(attempt+1),3000);
    if (!['ready','pending'].includes(data.status)) throw Error();
    const file = data.files?.find(f=>f.abi==='universal');
    if (!file) {
      $('#apk').textContent = 'Coming soon for Android';
      $('#scanStatus').textContent = 'Reports will appear here when an Android release is available.';
      state.textContent = 'Try the player preview.';
      $('#apk').removeAttribute('href');
      $('#apk').setAttribute('aria-disabled','true');
      return;
    }
    showReports(file.sha256, data.version, data.reports || []);
    state.textContent = data.version+'  ·  '+(file.bytes/1000000).toFixed(1)+' MB';
    $('#source').href = 'https://github.com/izalmakestuff/Chordly/releases/tag/'+encodeURIComponent(data.version);
  } catch { $('#scanStatus').textContent = 'Unable to check release details. Please try again later.'; state.textContent = 'Release details unavailable. Try the download again shortly.'; }
}
check();

function showReports(hash, version, published) {
  if (!/^[a-f0-9]{64}$/.test(hash) || typeof hash !== 'string') {
    $('#scanStatus').textContent = 'No valid fingerprint is available for this release.';
    return;
  }
  $('#apk').href = '/download?sha256=' + hash;
  $('#checksum').textContent = hash;
  $('#scanStatus').textContent = 'Chordly ' + version + ' · Check the latest results for this APK on each provider’s website.';
  for (const [id, name, url] of [
    ['#vt','VirusTotal','https://www.virustotal.com/gui/file/'+hash+'/detection'],
    ['#md','MetaDefender','https://metadefender.com/results/hash/'+hash.toUpperCase()+'/overview']
  ]) {
    $(id).href = url;
    $(id+' span').textContent = published.includes(name) ? 'View report ↗' : 'Report pending · Check provider ↗';
  }
  $('#copyHash').onclick = async () => {
    try {
      await navigator.clipboard.writeText(hash);
      $('#copyHash').textContent = 'Copied';
      setTimeout(()=>{ $('#copyHash').textContent = 'Copy hash'; },2000);
    } catch {
      const range = document.createRange();
      range.selectNodeContents($('#checksum'));
      const selection = window.getSelection();
      selection.removeAllRanges();
      selection.addRange(range);
      $('#copyHash').textContent = 'Copy manually';
    }
  };
  $('#scanData').hidden = false;
}
