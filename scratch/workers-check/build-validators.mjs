// Precompile actionSchema with Ajv's standalone mode, in Node, so the Worker never runs new Function.
import { writeFileSync } from 'node:fs';
import Ajv from 'ajv';
import standalone from 'ajv/dist/standalone/index.js';
import { actionSchema } from './src/schemas.mjs';
const ajv = new Ajv({ code: { source: true, esm: true } });
ajv.addSchema(actionSchema, 'action');
writeFileSync('src/validators.generated.mjs', standalone.default(ajv, { validateAction: 'action' }));
