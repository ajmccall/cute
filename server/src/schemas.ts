import { readFileSync } from 'node:fs';

// The checked-in contract is also the source for the service's response serializers.
const document = JSON.parse(readFileSync(new URL('../contract/openapi.json', import.meta.url), 'utf8')) as { components: { schemas: Record<string, unknown> } };
function expand(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(expand);
  if (value && typeof value === 'object') {
    const object = value as Record<string, unknown>;
    if (typeof object.$ref === 'string') {
      const name = object.$ref.replace('#/components/schemas/', '');
      if (!document.components.schemas[name]) throw new Error('Unknown contract schema');
      return expand(document.components.schemas[name]);
    }
    return Object.fromEntries(Object.entries(object).map(([key, item]) => [key, expand(item)]));
  }
  return value;
}
const schema = (name: string) => expand(document.components.schemas[name]) as Record<string, unknown>;
const error = schema('Error');
export function responses(success: string, statusCodes: number[] = [200, 400, 401, 409, 410, 422, 429]) {
  return Object.fromEntries(statusCodes.map(status => [String(status), status === 200 ? schema(success) : error]));
}
