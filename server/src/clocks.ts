import type { Color, State } from './store.js';

// Each Seat's remaining time as it stood at `at`. Which Clock runs follows from the game, so it isn't stored.
export type Clocks = { remainingMs: Record<Color, number>; at: number };
export const tenMinutes = 600_000;
export const freshClocks = (clockMs: number): Clocks => ({ remainingMs: { white: clockMs, black: clockMs }, at: 0 });

// The Seat on move, while play is on and once both Seats have moved: the position's move number passes 1 with Black's first move.
function runningSeat(g: State): Color | null {
  if (g.state !== 'playing' || !g.fen) return null;
  const [, turn, , , , moveNumber] = g.fen.split(' ');
  return moveNumber === '1' ? null : turn === 'w' ? 'white' : 'black';
}
export function clocksAt(g: State, now: number): { remainingMs: Record<Color, number>; running: Color | null } {
  const running = runningSeat(g), remainingMs = { ...g.clocks.remainingMs };
  if (running) remainingMs[running] = Math.max(0, remainingMs[running] - (now - g.clocks.at));
  return { remainingMs, running };
}
