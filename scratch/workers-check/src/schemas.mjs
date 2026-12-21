// actionSchema, copied from server/src/server.ts at 69d888c, the body schema with the most keywords.
const promotion = { queen: 'q', rook: 'r', bishop: 'b', knight: 'n' };
const uuid = { type: 'string', pattern: '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$' };
const base = { actionId: uuid, gameId: uuid, expectedRevision: { type: 'integer', minimum: 0 } };
export const actionSchema = {
  oneOf: [
    ...['move', 'queueMove'].map(kind => ({ type: 'object', additionalProperties: false, required: ['actionId', 'gameId', 'expectedRevision', 'kind', 'from', 'to'], properties: { ...base, kind: { const: kind }, from: { type: 'string', pattern: '^[a-h][1-8]$' }, to: { type: 'string', pattern: '^[a-h][1-8]$' }, promotion: { type: 'string', enum: Object.keys(promotion) } } })),
    { type: 'object', additionalProperties: false, required: ['actionId', 'gameId', 'expectedRevision', 'kind', 'decisionId', 'answer'], properties: { ...base, kind: { const: 'answerAutomatic' }, decisionId: uuid, answer: { type: 'string', enum: ['continue', 'stop'] } } },
    ...['offerDouble', 'take', 'decline', 'resign', 'nextGame', 'leaveMatch', 'offerDraw', 'acceptDraw', 'declineDraw'].map(kind => ({ type: 'object', additionalProperties: false, required: ['actionId', 'gameId', 'expectedRevision', 'kind'], properties: { ...base, kind: { const: kind } } })),
  ],
};
export const good = { actionId: '0b6f0d3e-6a55-4b6e-9a6b-1c2d3e4f5a6b', gameId: '1b6f0d3e-6a55-4b6e-9a6b-1c2d3e4f5a6b', expectedRevision: 3, kind: 'move', from: 'e2', to: 'e4' };
export const bad = { ...good, from: 'z9', extra: 1 };
