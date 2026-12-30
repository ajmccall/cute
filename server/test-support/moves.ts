import { Chess } from 'chess.js';

// A move as the contract sends it, in legalMoves and in moveHistory.
export type WireMove = { from: string; to: string; promotion?: string };
const letters: Record<string, string> = { queen: 'q', rook: 'r', bishop: 'b', knight: 'n' };

// The position a phone reaches by playing moves in order from the standard opening. An illegal move throws.
export function positionAfter(moves: WireMove[]): string {
  const chess = new Chess();
  for (const { from, to, promotion } of moves) chess.move({ from, to, ...(promotion ? { promotion: letters[promotion] } : {}) });
  return chess.fen();
}
