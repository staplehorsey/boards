// The Connect to a server dialog. Talks to the main process through
// window.connectDialog (connect-preload.cjs).
const form = document.getElementById('form');
const input = document.getElementById('url');
const error = document.getElementById('error');

const valid = text => {
  let value = text.trim();
  if (!value) return false;
  if (!/^[a-z][a-z0-9+.-]*:\/\//i.test(value)) value = 'https://' + value;
  try { const url = new URL(value); return (url.protocol === 'https:' || url.protocol === 'http:') && !!url.hostname; } catch { return false; }
};

form.addEventListener('submit', event => {
  event.preventDefault();
  if (!valid(input.value)) { error.hidden = false; input.focus(); return; }
  window.connectDialog.connect(input.value.trim());
});
input.addEventListener('input', () => { error.hidden = true; });
document.getElementById('cancel').addEventListener('click', () => window.connectDialog.cancel());
document.addEventListener('keydown', event => { if (event.key === 'Escape') window.connectDialog.cancel(); });

window.connectDialog.recentServers().then(servers => {
  if (!servers.length) return;
  const list = document.getElementById('recent');
  for (const {url} of servers) {
    const item = document.createElement('li');
    const button = document.createElement('button');
    button.type = 'button';
    button.textContent = url;
    button.addEventListener('click', () => window.connectDialog.connect(url));
    item.append(button);
    list.append(item);
  }
  document.getElementById('recent-section').hidden = false;
});
