import type { Chess, Square } from 'chess.js';

// The opening and endgame position tests are shared rules owned by local game, Automatic doubles.
export type Milestone = 'available'|'used'|'retired';
export type Milestones = {opening:Milestone;endgame:Milestone};
export const freshMilestones = ():Milestones => ({opening:'available',endgame:'available'});

const home:Record<string,[string,string]> = {b1:['w','n'],g1:['w','n'],c1:['w','b'],f1:['w','b'],b8:['b','n'],g8:['b','n'],c8:['b','b'],f8:['b','b']};
const clearedHomeSquares = (chess:Chess) => Object.entries(home).filter(([square,[color,kind]])=>{const piece=chess.get(square as Square);return !(piece && piece.color===color && piece.type===kind);}).length;
const openingMet = (chess:Chess) => clearedHomeSquares(chess)>=6;
const endgameMet = (chess:Chess) => chess.board().flat().filter(piece=>piece && piece.type!=='k' && piece.type!=='p').length<=4;

// The endgame milestone is checked first and retires an unspent opening milestone; a spent milestone never re-arms.
export function spendMilestone(milestones:Milestones,chess:Chess):boolean {
  if(milestones.endgame==='available' && endgameMet(chess)) {milestones.endgame='used';if(milestones.opening==='available') milestones.opening='retired';return true;}
  if(milestones.opening==='available' && openingMet(chess)) {milestones.opening='used';return true;}
  return false;
}
