'use strict';
(() => {
  const fromQR = !location.search && location.hash.startsWith('#');
  const query = new URLSearchParams(fromQR ? location.hash.slice(1) : location.search);
  const handoff = document.querySelector('#handoff');
  history.replaceState(null, '', location.pathname);
  const message = document.querySelector('#message');
  const back = document.querySelector('#back');
  const help = document.querySelector('#help');
  const one = key => query.getAll(key).length === 1 ? query.get(key) : null;
  const state = one('state');
  const code = one('code');
  const denied = query.has('error');
  if ((location.search && location.hash && location.hash !== "#_") || !/^chordly_[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/.test(state || '') ||
      (query.has('iss') && one('iss') !== 'https://discord.com') ||
      (denied ? (!one('error') || query.has('code')) : (!code || code.length > 2048))) {
    message.textContent = 'Invalid or expired sign-in. Generate a new link in Chordly.';
    return;
  }
  const params = new URLSearchParams({state});
  if (denied) params.set('error', 'access_denied');
  else params.set('code', code);
  message.textContent = denied ? 'Authorization was cancelled. Return to the app to try again.' :
    'Discord replied. Finish on the phone where you started sign-in.';
  if (handoff && !denied && !fromQR) {
    handoff.hidden = false;
    back.textContent = 'Already on your phone? Return to Chordly';
  }
  help.textContent = 'Allow your browser to open Chordly when prompted. Only continue if you started this sign-in.';
  back.disabled = false;
  back.onclick = () => {
    location.href = 'discord-1584275481031737527:/authorize/callback?' + params;
  };
  setTimeout(() => {
    if (handoff) handoff.remove();
    back.disabled = true;
    back.onclick = null;
    message.textContent = 'Sign-in expired. Generate a new link in Chordly.';
    help.textContent = '';
  }, 180000);
  window.addEventListener('pagehide', () => {
    if (handoff) handoff.remove();
  }, {once:true});
})();
