// Times, in Node 24 (V8, as workerd), the chess.js work one move request and one poll do in server/src (69d888c).
import { Chess } from 'chess.js';
const fens = {
  start: 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1',
  middlegame: 'r1bq1rk1/pp2bppp/2n1pn2/2pp4/3P4/2PBPN2/PP1N1PPP/R1BQK2R w KQ - 0 8',
  busy: 'r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1',
};
// A move request: parse, list legal moves, find the chosen one, move, end-of-game checks, board scans, then the snapshot's own parse and move list.
function moveRequest(fen) {
  const chess = new Chess(fen);
  const legal = chess.moves({ verbose: true });
  const m = legal[0];
  chess.move({ from: m.from, to: m.to, ...(m.promotion ? { promotion: m.promotion } : {}) });
  const after = chess.fen();
  chess.isCheckmate(); chess.isStalemate(); chess.board().flat().filter(Boolean).length;
  const snap = new Chess(after); snap.isCheck(); snap.moves({ verbose: true });
  return after;
}
// A poll: the snapshot builds a Chess from the FEN and lists the seat's legal moves.
function poll(fen) { const c = new Chess(fen); c.isCheck(); return c.moves({ verbose: true }).length; }
for (const [name, fen] of Object.entries(fens)) {
  for (const [label, f] of [['move', moveRequest], ['poll', poll]]) {
    const cold = process.cpuUsage(); f(fen); const coldUs = process.cpuUsage(cold).user;
    for (let i = 0; i < 200; i++) f(fen);
    const n = 2000, t = process.cpuUsage(); for (let i = 0; i < n; i++) f(fen); const us = process.cpuUsage(t).user / n;
    console.log(`${name.padEnd(10)} ${label}: first call ${(coldUs / 1000).toFixed(2)} ms, warm ${(us / 1000).toFixed(3)} ms`);
  }
}
