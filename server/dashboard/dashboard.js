const table = document.querySelector('table');
const refresh = document.querySelector('#refresh');
const updated = document.querySelector('#updated');
const warning = document.querySelector('#warning');
const count = document.querySelector('#count');
const copied = document.querySelector('#copied');
const statusText = {
  waiting: 'Waiting for opponent',
  whiteToMove: 'White to move',
  blackToMove: 'Black to move',
  awaitingDouble: 'Awaiting double response',
  awaitingAutomatic: 'Awaiting automatic double decision',
  awaitingDraw: 'Awaiting draw offer response',
  betweenGames: 'Between games',
};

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

async function load() {
  if (refresh.disabled) return;
  refresh.disabled = true;
  try {
    const response = await fetch('/api/open-matches', { signal: AbortSignal.timeout(4500) });
    if (!response.ok) throw new Error('Read failed');
    const { matches } = await response.json();
    table.tBodies[0].replaceChildren(...matches.map(rowFor));
    table.hidden = !matches.length;
    document.querySelector('#empty').hidden = matches.length !== 0;
    count.textContent = `(${matches.length})`;
    updated.textContent = `Last updated ${new Date().toLocaleTimeString()}`;
    warning.hidden = true;
  } catch {
    if (!count.textContent) updated.textContent = '';
    warning.textContent = count.textContent
      ? 'Refresh failed. Showing stale data. Retrying automatically.'
      : 'Could not load open matches. Retrying automatically.';
    warning.hidden = false;
  } finally {
    refresh.disabled = false;
  }
}

refresh.onclick = load;
load();
setInterval(load, 5000);
