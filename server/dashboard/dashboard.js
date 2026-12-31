const refresh = document.querySelector('#refresh');
const updated = document.querySelector('#updated');
const warning = document.querySelector('#warning');
const copied = document.querySelector('#copied');
let loaded = false;
const statusText = {
  waiting: 'Waiting for opponent',
  whiteToMove: 'White to move',
  blackToMove: 'Black to move',
  awaitingDouble: 'Awaiting double response',
  awaitingAutomatic: 'Awaiting automatic double decision',
  betweenGames: 'Between games',
};
const nowText = { waiting: 'Waiting', playing: 'Playing' };

function copyButton(label, id) {
  const button = document.createElement('button');
  button.textContent = `${label.padEnd(6)}${id}`;
  button.setAttribute('aria-label', `Copy ${label.toLowerCase()} ID ${id}`);
  button.onclick = async () => {
    try {
      await navigator.clipboard.writeText(id);
      copied.textContent = `${label} ID copied.`;
    } catch {
      copied.textContent = `Copy failed. Select the ${label.toLowerCase()} ID manually: ${id}`;
    }
  };
  return button;
}

function seatText(seat) {
  return seat ? `${seat.name} · ${seat.points}` : 'Vacant';
}

function rowFor(match) {
  const row = document.createElement('tr');
  row.insertCell().textContent = new Date(match.createdAt).toLocaleString();
  row.insertCell().textContent = seatText(match.white);
  row.insertCell().textContent = seatText(match.black);
  row.insertCell().textContent = match.stake;
  row.insertCell().textContent = statusText[match.status];
  row.insertCell().append(copyButton('Match', match.matchId), copyButton('Game', match.gameId));
  return row;
}

function playerRow(player) {
  const row = document.createElement('tr');
  row.insertCell().textContent = player.name ?? 'No name yet';
  row.insertCell().textContent = player.matchesFinished;
  row.insertCell().textContent = player.matchesWon;
  row.insertCell().textContent = nowText[player.now] ?? '';
  return row;
}

function show(id, rows) {
  const section = document.getElementById(id);
  const table = section.querySelector('table');
  table.tBodies[0].replaceChildren(...rows);
  table.hidden = !rows.length;
  section.querySelector('.empty').hidden = rows.length !== 0;
  section.querySelector('.count').textContent = `(${rows.length})`;
}

async function read(path) {
  const response = await fetch(path, { signal: AbortSignal.timeout(4500) });
  if (!response.ok) throw new Error('Read failed');
  return response.json();
}

// Both lists describe one moment: either both tables update, or neither does and the page is marked stale.
async function load() {
  if (refresh.disabled) return;
  refresh.disabled = true;
  try {
    const [{ matches }, { players }] = await Promise.all([read('/admin/api/open-matches'), read('/admin/api/players')]);
    show('matches', matches.map(rowFor));
    show('players', players.map(playerRow));
    loaded = true;
    updated.textContent = `Last updated ${new Date().toLocaleTimeString()}`;
    warning.hidden = true;
  } catch {
    if (!loaded) updated.textContent = '';
    warning.textContent = loaded
      ? 'Refresh failed. Showing stale data. Retrying automatically.'
      : 'Could not load the admin page. Retrying automatically.';
    warning.hidden = false;
  } finally {
    refresh.disabled = false;
  }
}

refresh.onclick = load;
load();
// Each read costs rows of the day's free allowance, so a page nobody sees stays as it is.
setInterval(() => { if (!document.hidden) load(); }, 30_000);
